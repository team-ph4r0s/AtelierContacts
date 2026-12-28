package team.pharos.files.data

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.Settings
import androidx.core.content.ContextCompat
import java.io.File
import java.util.Locale
import team.pharos.files.core.RecentMediaFilter
import team.pharos.files.core.StorageAccessStatus
import team.pharos.files.core.StorageRoot
import team.pharos.files.core.StorageRootType

object DeviceStorageVolumeProvider {
    const val ROOT_ID_SANDBOX = "sandbox"
    const val ROOT_ID_INTERNAL = "internal"

    private const val DEFAULT_PRIMARY_STORAGE_PATH = "/storage/emulated/0"
    private const val STORAGE_MOUNT_PREFIX = "/storage"

    private val SAFE_ID_CHARS_REGEX = Regex("[^a-zA-Z0-9_-]")
    private val SAFE_VOLUME_SEGMENT_REGEX = Regex("^[A-Za-z0-9._-]+$")

    fun checkStorageAccess(context: Context): StorageAccessStatus {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val granted = try {
                Environment.isExternalStorageManager()
            } catch (_: Exception) {
                false
            } catch (_: LinkageError) {
                false
            }
            if (granted) {
                StorageAccessStatus.ALL_FILES_GRANTED
            } else {
                StorageAccessStatus.SAF_OR_SANDBOX_ONLY
            }
        } else {
            val hasRead = isPermissionGranted(context, Manifest.permission.READ_EXTERNAL_STORAGE)
            val hasWrite = if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
                isPermissionGranted(context, Manifest.permission.WRITE_EXTERNAL_STORAGE)
            } else {
                true
            }
            if (hasRead && hasWrite) {
                StorageAccessStatus.LEGACY_STORAGE_GRANTED
            } else {
                StorageAccessStatus.SAF_OR_SANDBOX_ONLY
            }
        }
    }

    fun hasFullFilesystemAccess(context: Context): Boolean =
        when (checkStorageAccess(context)) {
            StorageAccessStatus.ALL_FILES_GRANTED,
            StorageAccessStatus.LEGACY_STORAGE_GRANTED -> true
            StorageAccessStatus.SAF_OR_SANDBOX_ONLY -> false
        }

    fun listStorageRoots(
        context: Context,
        sandboxRoot: File,
        isRu: Boolean
    ): List<StorageRoot> {
        val roots = ArrayList<StorageRoot>(4)
        val seenPaths = LinkedHashSet<String>()
        val usedIds = HashSet<String>().apply {
            add(ROOT_ID_SANDBOX)
            add(ROOT_ID_INTERNAL)
        }

        val canonicalSandbox = safeCanonicalFile(sandboxRoot)

        if (hasFullFilesystemAccess(context)) {
            val storageManager = runSafe { context.getSystemService(StorageManager::class.java) }
            val externalDirRoots = discoverExternalFileDirRoots(context)

            val primaryDir = resolvePrimaryStorageDirectory(storageManager, externalDirRoots)
            if (primaryDir != null && seenPaths.add(primaryDir.path)) {
                val (totalBytes, freeBytes) = readStorageSpace(primaryDir, fallbackToParent = false)
                roots.add(
                    StorageRoot(
                        id = ROOT_ID_INTERNAL,
                        label = if (isRu) "Память телефона" else "Phone storage",
                        rootPath = primaryDir.path,
                        type = StorageRootType.INTERNAL,
                        totalBytes = totalBytes,
                        freeBytes = freeBytes,
                        isRemovable = false,
                        isPrimary = true
                    )
                )
            }

            val volumes = runSafe { storageManager?.storageVolumes }.orEmpty()
            for (volume in volumes) {
                if (runSafe { volume.isPrimary } == true) continue
                if (runSafe { volume.isRemovable } != true) continue
                if (!isVolumeMounted(volume)) continue

                val volumeDir = resolveRemovableVolumeDirectory(volume, externalDirRoots) ?: continue
                if (!isReadableDirectory(volumeDir)) continue

                val canonicalDir = safeCanonicalFile(volumeDir)
                if (canonicalDir.path == canonicalSandbox.path) continue
                if (!seenPaths.add(canonicalDir.path)) continue

                val rawDescription = runSafe { volume.getDescription(context) }.orEmpty()
                val volumeUuid = runSafe { volume.uuid }
                val type = classifyRemovableVolumeType(rawDescription, canonicalDir.path)
                val label = resolveRemovableLabel(rawDescription, type, isRu)
                val id = buildUniqueVolumeId(type, volumeUuid, canonicalDir.name, usedIds)
                val (totalBytes, freeBytes) = readStorageSpace(canonicalDir, fallbackToParent = false)

                roots.add(
                    StorageRoot(
                        id = id,
                        label = label,
                        rootPath = canonicalDir.path,
                        type = type,
                        totalBytes = totalBytes,
                        freeBytes = freeBytes,
                        isRemovable = true,
                        isPrimary = false
                    )
                )
            }

            for (candidateDir in externalDirRoots) {
                if (candidateDir.path == canonicalSandbox.path) continue
                if (runSafe { Environment.isExternalStorageEmulated(candidateDir) } == true) continue
                if (!isReadableDirectory(candidateDir)) continue
                if (!seenPaths.add(candidateDir.path)) continue

                val type = classifyRemovableVolumeType("", candidateDir.path)
                val label = resolveRemovableLabel("", type, isRu)
                val id = buildUniqueVolumeId(type, null, candidateDir.name, usedIds)
                val (totalBytes, freeBytes) = readStorageSpace(candidateDir, fallbackToParent = false)

                roots.add(
                    StorageRoot(
                        id = id,
                        label = label,
                        rootPath = candidateDir.path,
                        type = type,
                        totalBytes = totalBytes,
                        freeBytes = freeBytes,
                        isRemovable = true,
                        isPrimary = false
                    )
                )
            }
        }

        val (sandboxTotal, sandboxFree) = readStorageSpace(canonicalSandbox, fallbackToParent = true)
        roots.add(
            StorageRoot(
                id = ROOT_ID_SANDBOX,
                label = if (isRu) "Память приложения" else "App storage",
                rootPath = canonicalSandbox.path,
                type = StorageRootType.SANDBOX,
                totalBytes = sandboxTotal,
                freeBytes = sandboxFree,
                isRemovable = false,
                isPrimary = false
            )
        )

        return roots
    }

    fun buildAllFilesAccessIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.fromParts("package", context.packageName, null)
            )
        } else {
            buildAppDetailsSettingsIntent(context)
        }
    }

    fun buildFallbackAllFilesAccessIntent(context: Context? = null): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
        } else if (context != null) {
            buildAppDetailsSettingsIntent(context)
        } else {
            Intent(Settings.ACTION_SETTINGS)
        }
    }

    fun buildAppDetailsSettingsIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        )

    fun classifyRecentFilter(
        fileName: String,
        mimeType: String = ""
    ): RecentMediaFilter = classifyRecentFilterInternal(fileName, mimeType)

    internal fun extractVolumeRootFromAppExternalDir(dir: File): File? {
        val path = dir.path
        val marker = "${File.separator}Android${File.separator}data${File.separator}"
        val markerIndex = path.indexOf(marker)
        if (markerIndex <= 0) return null
        val rootPath = path.substring(0, markerIndex)
        if (rootPath.isBlank()) return null
        return File(rootPath)
    }

    internal fun classifyRemovableVolumeType(
        description: String,
        volumePath: String
    ): StorageRootType {
        val normalizedDesc = description.trim().lowercase(Locale.ROOT)
        val normalizedPath = volumePath.trim().lowercase(Locale.ROOT)
        val isOtg = OTG_DESCRIPTION_HINTS.any { normalizedDesc.contains(it) } ||
            OTG_PATH_HINTS.any { normalizedPath.contains(it) }
        return if (isOtg) StorageRootType.OTG else StorageRootType.SD_CARD
    }

    private fun resolvePrimaryStorageDirectory(
        storageManager: StorageManager?,
        externalDirRoots: List<File>
    ): File? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && storageManager != null) {
            val primaryVolume = runSafe { storageManager.primaryStorageVolume }
            if (primaryVolume != null && isVolumeMounted(primaryVolume)) {
                val volumeDir = try {
                    primaryVolume.directory
                } catch (_: Exception) {
                    null
                } catch (_: LinkageError) {
                    null
                }
                if (volumeDir != null && isReadableDirectory(volumeDir)) {
                    return safeCanonicalFile(volumeDir)
                }
            }
        }

        val legacyDir = getLegacyExternalStorageDirectory()
        if (legacyDir != null && isReadableDirectory(legacyDir)) {
            return safeCanonicalFile(legacyDir)
        }

        val fallbackEmulated = File(DEFAULT_PRIMARY_STORAGE_PATH)
        if (isReadableDirectory(fallbackEmulated)) {
            return safeCanonicalFile(fallbackEmulated)
        }

        val firstExternalRoot = externalDirRoots.firstOrNull { isReadableDirectory(it) }
        return firstExternalRoot?.let(::safeCanonicalFile)
    }

    @Suppress("DEPRECATION")
    private fun getLegacyExternalStorageDirectory(): File? =
        runSafe { Environment.getExternalStorageDirectory() }

    private fun resolveRemovableVolumeDirectory(
        volume: StorageVolume,
        externalDirRoots: List<File>
    ): File? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val directDir = try {
                volume.directory
            } catch (_: Exception) {
                null
            } catch (_: LinkageError) {
                null
            }
            if (directDir != null && isReadableDirectory(directDir)) {
                return directDir
            }
        }

        val uuid = runSafe { volume.uuid }?.trim().orEmpty()
        if (uuid.isNotEmpty()) {
            val matchedExternal = externalDirRoots.firstOrNull { candidate ->
                candidate.name.equals(uuid, ignoreCase = true) && isReadableDirectory(candidate)
            }
            if (matchedExternal != null) {
                return matchedExternal
            }
            if (SAFE_VOLUME_SEGMENT_REGEX.matches(uuid)) {
                val storageMount = File(STORAGE_MOUNT_PREFIX, uuid)
                if (isReadableDirectory(storageMount)) {
                    return storageMount
                }
            }
        }

        return null
    }

    private fun discoverExternalFileDirRoots(context: Context): List<File> {
        val dirs = runSafe { ContextCompat.getExternalFilesDirs(context, null) } ?: return emptyList()
        val roots = ArrayList<File>(dirs.size)
        val seen = HashSet<String>()
        for (dir in dirs) {
            if (dir == null) continue
            val root = extractVolumeRootFromAppExternalDir(dir) ?: continue
            if (!isReadableDirectory(root)) continue
            val canonical = safeCanonicalFile(root)
            if (seen.add(canonical.path)) {
                roots.add(canonical)
            }
        }
        return roots
    }

    private fun isVolumeMounted(volume: StorageVolume): Boolean {
        val state = runSafe { volume.state } ?: return false
        return state == Environment.MEDIA_MOUNTED || state == Environment.MEDIA_MOUNTED_READ_ONLY
    }

    private fun isPermissionGranted(context: Context, permission: String): Boolean =
        runSafe {
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        } ?: false

    private fun isReadableDirectory(dir: File): Boolean =
        runSafe { dir.exists() && dir.isDirectory && dir.canRead() } ?: false

    private fun safeCanonicalFile(file: File): File =
        runSafe { file.canonicalFile } ?: file.absoluteFile

    private fun readStorageSpace(
        dir: File,
        fallbackToParent: Boolean
    ): Pair<Long, Long> {
        val target = resolveStatTarget(dir, fallbackToParent) ?: return 0L to 0L
        return runSafe {
            val statFs = StatFs(target.path)
            val total = statFs.totalBytes.coerceAtLeast(0L)
            val free = statFs.availableBytes.coerceAtLeast(0L)
            total to free
        } ?: (0L to 0L)
    }

    private fun resolveStatTarget(dir: File, fallbackToParent: Boolean): File? {
        if (runSafe { dir.exists() } == true) return dir
        if (!fallbackToParent) return null
        var current = dir.parentFile
        while (current != null) {
            if (runSafe { current.exists() } == true) return current
            current = current.parentFile
        }
        return null
    }

    private fun resolveRemovableLabel(
        rawDescription: String,
        type: StorageRootType,
        isRu: Boolean
    ): String {
        val trimmed = rawDescription.trim()
        val defaultLabel = when (type) {
            StorageRootType.OTG -> if (isRu) "USB-накопитель" else "USB drive"
            else -> if (isRu) "SD-карта" else "SD card"
        }
        if (trimmed.isEmpty()) return defaultLabel
        val lower = trimmed.lowercase(Locale.ROOT)
        if (lower in GENERIC_SD_LABELS) {
            return if (isRu) "SD-карта" else "SD card"
        }
        if (lower in GENERIC_OTG_LABELS) {
            return if (isRu) "USB-накопитель" else "USB drive"
        }
        return trimmed
    }

    private fun buildUniqueVolumeId(
        type: StorageRootType,
        uuid: String?,
        fallbackName: String,
        usedIds: MutableSet<String>
    ): String {
        val prefix = if (type == StorageRootType.OTG) "otg" else "sd"
        val rawSuffix = uuid?.takeIf { it.isNotBlank() } ?: fallbackName
        val sanitized = SAFE_ID_CHARS_REGEX.replace(rawSuffix.trim().lowercase(Locale.ROOT), "_")
            .trim('_')
        val baseId = if (sanitized.isNotEmpty()) "${prefix}_$sanitized" else prefix
        if (usedIds.add(baseId)) return baseId
        var counter = 2
        while (true) {
            val candidate = "${baseId}_$counter"
            if (usedIds.add(candidate)) return candidate
            counter++
        }
    }

    private inline fun <T> runSafe(block: () -> T): T? = try {
        block()
    } catch (_: Exception) {
        null
    } catch (_: LinkageError) {
        null
    }

    private val OTG_DESCRIPTION_HINTS = listOf(
        "usb",
        "otg",
        "flash",
        "thumb",
        "pendrive",
        "mass storage",
        "накопитель",
        "флеш"
    )

    private val OTG_PATH_HINTS = listOf(
        "/usbdisk",
        "/usb",
        "/otg",
        "/udisk"
    )

    private val GENERIC_SD_LABELS = setOf(
        "sd card",
        "sd-карта",
        "sdcard",
        "external storage",
        "внешнее хранилище"
    )

    private val GENERIC_OTG_LABELS = setOf(
        "usb drive",
        "usb storage",
        "usb-накопитель",
        "usb накопитель"
    )
}

fun classifyRecentFilter(
    fileName: String,
    mimeType: String = ""
): RecentMediaFilter = classifyRecentFilterInternal(fileName, mimeType)

private fun classifyRecentFilterInternal(
    fileName: String,
    mimeType: String
): RecentMediaFilter {
    val normalizedMime = mimeType
        .trim()
        .lowercase(Locale.ROOT)
        .substringBefore(';')
        .trim()
    val extension = extractFileExtension(fileName)

    if (extension in APK_EXTENSIONS || normalizedMime == MIME_ANDROID_PACKAGE) {
        return RecentMediaFilter.APK
    }

    if (normalizedMime.startsWith("image/")) {
        return RecentMediaFilter.IMAGES
    }
    if (normalizedMime.startsWith("video/")) {
        return RecentMediaFilter.VIDEOS
    }
    if (normalizedMime.startsWith("audio/")) {
        return RecentMediaFilter.AUDIO
    }

    if (extension.isNotEmpty()) {
        if (extension in IMAGE_EXTENSIONS) {
            return RecentMediaFilter.IMAGES
        }
        if (extension in VIDEO_EXTENSIONS && !normalizedMime.startsWith("text/")) {
            return RecentMediaFilter.VIDEOS
        }
        if (extension in AUDIO_EXTENSIONS) {
            return RecentMediaFilter.AUDIO
        }
        if (extension in ARCHIVE_EXTENSIONS) {
            return RecentMediaFilter.ARCHIVES
        }
        if (extension in DOCUMENT_EXTENSIONS) {
            return RecentMediaFilter.DOCUMENTS
        }
    }

    if (normalizedMime in ARCHIVE_MIME_TYPES) {
        return RecentMediaFilter.ARCHIVES
    }
    if (normalizedMime.startsWith("text/") || normalizedMime in DOCUMENT_MIME_TYPES) {
        return RecentMediaFilter.DOCUMENTS
    }

    return RecentMediaFilter.ALL
}

private fun extractFileExtension(fileName: String): String {
    val trimmed = fileName.trim()
    if (trimmed.isEmpty()) return ""
    val slashIndex = maxOf(trimmed.lastIndexOf('/'), trimmed.lastIndexOf('\\'))
    val baseName = if (slashIndex >= 0) trimmed.substring(slashIndex + 1) else trimmed
    val dotIndex = baseName.lastIndexOf('.')
    if (dotIndex <= 0 || dotIndex >= baseName.lastIndex) return ""
    return baseName.substring(dotIndex + 1).lowercase(Locale.ROOT)
}

private const val MIME_ANDROID_PACKAGE = "application/vnd.android.package-archive"

private val APK_EXTENSIONS = setOf(
    "apk",
    "apks",
    "xapk",
    "apkm",
    "aab"
)

private val IMAGE_EXTENSIONS = setOf(
    "jpg",
    "jpeg",
    "png",
    "gif",
    "webp",
    "bmp",
    "heic",
    "heif",
    "avif",
    "svg",
    "ico",
    "tif",
    "tiff",
    "raw",
    "dng",
    "cr2",
    "nef",
    "arw"
)

private val VIDEO_EXTENSIONS = setOf(
    "mp4",
    "mkv",
    "mov",
    "avi",
    "webm",
    "wmv",
    "flv",
    "3gp",
    "3gpp",
    "m4v",
    "mpg",
    "mpeg",
    "mts",
    "m2ts",
    "vob",
    "ogv",
    "ts"
)

private val AUDIO_EXTENSIONS = setOf(
    "mp3",
    "wav",
    "flac",
    "aac",
    "m4a",
    "ogg",
    "oga",
    "opus",
    "wma",
    "amr",
    "mid",
    "midi",
    "aiff",
    "aif",
    "ac3"
)

private val DOCUMENT_EXTENSIONS = setOf(
    "pdf",
    "doc",
    "docx",
    "xls",
    "xlsx",
    "ppt",
    "pptx",
    "odt",
    "ods",
    "odp",
    "rtf",
    "txt",
    "md",
    "markdown",
    "csv",
    "tsv",
    "epub",
    "fb2",
    "djvu",
    "pages",
    "numbers",
    "key",
    "json",
    "xml",
    "yaml",
    "yml",
    "html",
    "htm",
    "log",
    "ini",
    "cfg",
    "conf"
)

private val ARCHIVE_EXTENSIONS = setOf(
    "zip",
    "tar",
    "gz",
    "tgz",
    "bz2",
    "tbz",
    "tbz2",
    "xz",
    "txz",
    "7z",
    "rar",
    "zst",
    "lz",
    "lz4",
    "lzma",
    "cab",
    "iso",
    "dmg",
    "jar",
    "war",
    "ear",
    "phvault"
)

private val ARCHIVE_MIME_TYPES = setOf(
    "application/zip",
    "application/x-zip-compressed",
    "application/x-tar",
    "application/gzip",
    "application/x-gzip",
    "application/x-bzip2",
    "application/x-xz",
    "application/zstd",
    "application/x-zstd",
    "application/x-7z-compressed",
    "application/vnd.rar",
    "application/x-rar-compressed",
    "application/x-compress",
    "application/x-archive",
    "application/java-archive",
    "application/x-pharos-vault"
)

private val DOCUMENT_MIME_TYPES = setOf(
    "application/pdf",
    "application/msword",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "application/vnd.ms-excel",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "application/vnd.ms-powerpoint",
    "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    "application/vnd.oasis.opendocument.text",
    "application/vnd.oasis.opendocument.spreadsheet",
    "application/vnd.oasis.opendocument.presentation",
    "application/rtf",
    "application/epub+zip",
    "application/json",
    "application/xml",
    "application/xhtml+xml",
    "application/x-fictionbook+xml"
)
