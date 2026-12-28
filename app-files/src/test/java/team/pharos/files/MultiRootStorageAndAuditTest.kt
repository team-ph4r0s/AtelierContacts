package team.pharos.files

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.w3c.dom.Document
import org.w3c.dom.Element
import team.pharos.files.core.FileTab
import team.pharos.files.core.RecentMediaFilter
import team.pharos.files.core.StorageAccessStatus
import team.pharos.files.core.StorageRoot
import team.pharos.files.core.StorageRootType
import team.pharos.files.data.DeviceStorageVolumeProvider
import team.pharos.files.data.FilesRepository
import team.pharos.files.data.WorkspaceFileOps
import team.pharos.files.data.classifyRecentFilter
import team.pharos.files.ui.FilesUiState

class MultiRootStorageAndAuditTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // -------------------------------------------------------------------------
    // StorageRoot.usedBytes & usedFraction edge cases
    // -------------------------------------------------------------------------

    @Test
    fun storageRoot_zeroAndNegativeTotalsProduceZeroUsage() {
        val zeroTotal = StorageRoot(
            id = "zero",
            label = "Zero",
            rootPath = "/storage/zero",
            type = StorageRootType.INTERNAL,
            totalBytes = 0L,
            freeBytes = 0L
        )
        assertEquals(0L, zeroTotal.usedBytes)
        assertEquals(0f, zeroTotal.usedFraction, 0.0001f)

        val zeroTotalPositiveFree = zeroTotal.copy(freeBytes = 1024L)
        assertEquals(0L, zeroTotalPositiveFree.usedBytes)
        assertEquals(0f, zeroTotalPositiveFree.usedFraction, 0.0001f)

        val negativeTotal = zeroTotal.copy(totalBytes = -500L, freeBytes = 100L)
        assertEquals(0L, negativeTotal.usedBytes)
        assertEquals(0f, negativeTotal.usedFraction, 0.0001f)
    }

    @Test
    fun storageRoot_freeExceedingTotalClampsToZeroUsage() {
        val overReportedFree = StorageRoot(
            id = "over",
            label = "Over",
            rootPath = "/storage/over",
            type = StorageRootType.SD_CARD,
            totalBytes = 1_000L,
            freeBytes = 1_500L
        )
        assertEquals(0L, overReportedFree.usedBytes)
        assertEquals(0f, overReportedFree.usedFraction, 0.0001f)
    }

    @Test
    fun storageRoot_normalAndBoundaryRatiosComputeAccurately() {
        val halfUsed = StorageRoot(
            id = "half",
            label = "Internal",
            rootPath = "/storage/emulated/0",
            type = StorageRootType.INTERNAL,
            totalBytes = 128_000_000_000L,
            freeBytes = 64_000_000_000L,
            isPrimary = true
        )
        assertEquals(64_000_000_000L, halfUsed.usedBytes)
        assertEquals(0.5f, halfUsed.usedFraction, 0.0001f)

        val quarterUsed = halfUsed.copy(totalBytes = 4_000L, freeBytes = 3_000L)
        assertEquals(1_000L, quarterUsed.usedBytes)
        assertEquals(0.25f, quarterUsed.usedFraction, 0.0001f)

        val completelyFull = halfUsed.copy(totalBytes = 10_000L, freeBytes = 0L)
        assertEquals(10_000L, completelyFull.usedBytes)
        assertEquals(1.0f, completelyFull.usedFraction, 0.0001f)

        val completelyEmpty = halfUsed.copy(totalBytes = 10_000L, freeBytes = 10_000L)
        assertEquals(0L, completelyEmpty.usedBytes)
        assertEquals(0.0f, completelyEmpty.usedFraction, 0.0001f)

        val negativeFree = halfUsed.copy(totalBytes = 10_000L, freeBytes = -500L)
        assertEquals(10_000L, negativeFree.usedBytes)
        assertEquals(1.0f, negativeFree.usedFraction, 0.0001f)
    }

    // -------------------------------------------------------------------------
    // classifyRecentFilter across all categories + edge cases
    // -------------------------------------------------------------------------

    @Test
    fun classifyRecentFilter_recognizesAllCategoriesByExtensionAndMime() {
        val imageNames = listOf("photo.jpg", "IMG_001.JPEG", "diagram.png", "anim.gif", "shot.webp", "raw.heic", "icon.svg", "camera.dng")
        for (name in imageNames) {
            assertEquals("Expected IMAGES for $name", RecentMediaFilter.IMAGES, classifyRecentFilter(name))
        }
        assertEquals(RecentMediaFilter.IMAGES, classifyRecentFilter("blob_no_ext", "image/jpeg"))

        val videoNames = listOf("clip.mp4", "movie.MKV", "capture.mov", "demo.avi", "stream.webm", "clip.3gp", "broadcast.ts")
        for (name in videoNames) {
            assertEquals("Expected VIDEOS for $name", RecentMediaFilter.VIDEOS, classifyRecentFilter(name))
        }
        assertEquals(RecentMediaFilter.VIDEOS, classifyRecentFilter("blob_no_ext", "video/mp4; codecs=avc1"))
        // TypeScript source with explicit text/ MIME must not be misclassified as video.
        assertEquals(RecentMediaFilter.DOCUMENTS, classifyRecentFilter("index.ts", "text/typescript"))

        val audioNames = listOf("track.mp3", "voice.wav", "album.FLAC", "memo.m4a", "note.ogg", "call.opus", "ring.aac")
        for (name in audioNames) {
            assertEquals("Expected AUDIO for $name", RecentMediaFilter.AUDIO, classifyRecentFilter(name))
        }
        assertEquals(RecentMediaFilter.AUDIO, classifyRecentFilter("stream", "audio/mpeg"))

        val documentNames = listOf(
            "report.pdf", "letter.doc", "plan.DOCX", "budget.xlsx", "deck.pptx",
            "notes.txt", "readme.md", "table.csv", "book.epub", "novel.fb2", "config.json", "page.html"
        )
        for (name in documentNames) {
            assertEquals("Expected DOCUMENTS for $name", RecentMediaFilter.DOCUMENTS, classifyRecentFilter(name))
        }
        assertEquals(RecentMediaFilter.DOCUMENTS, classifyRecentFilter("unnamed", "application/pdf"))
        assertEquals(RecentMediaFilter.DOCUMENTS, classifyRecentFilter("unnamed", "text/plain; charset=utf-8"))

        val archiveNames = listOf("bundle.zip", "backup.tar", "dump.gz", "src.tgz", "data.7z", "pack.rar", "vault.phvault", "disk.iso")
        for (name in archiveNames) {
            assertEquals("Expected ARCHIVES for $name", RecentMediaFilter.ARCHIVES, classifyRecentFilter(name))
        }
        assertEquals(RecentMediaFilter.ARCHIVES, classifyRecentFilter("no_ext", "application/zip"))
        assertEquals(RecentMediaFilter.ARCHIVES, classifyRecentFilter("no_ext", "application/x-pharos-vault"))

        val apkNames = listOf("app-release.apk", "split.APKS", "bundle.xapk", "pkg.apkm", "store.aab")
        for (name in apkNames) {
            assertEquals("Expected APK for $name", RecentMediaFilter.APK, classifyRecentFilter(name))
        }
        assertEquals(
            RecentMediaFilter.APK,
            DeviceStorageVolumeProvider.classifyRecentFilter("installer", "application/vnd.android.package-archive")
        )

        val unknownNames = listOf("README", ".gitignore", "file.unknownext", "binary.bin", "trailingdot.", "")
        for (name in unknownNames) {
            assertEquals("Expected ALL fallback for '$name'", RecentMediaFilter.ALL, classifyRecentFilter(name))
        }
        assertEquals(RecentMediaFilter.ALL, classifyRecentFilter("opaque.dat", "application/octet-stream"))
    }

    @Test
    fun deviceStorageVolumeProvider_extractsVolumeRootAndClassifiesOtgVsSd() {
        val externalAppDir = File(
            listOf("storage", "1234-ABCD", "Android", "data", "team.pharos.files", "files")
                .joinToString(File.separator, prefix = File.separator)
        )
        val extracted = DeviceStorageVolumeProvider.extractVolumeRootFromAppExternalDir(externalAppDir)
        assertEquals(
            "${File.separator}storage${File.separator}1234-ABCD",
            extracted?.path
        )

        assertEquals(
            StorageRootType.OTG,
            DeviceStorageVolumeProvider.classifyRemovableVolumeType("SanDisk USB Drive", "/storage/1234-5678")
        )
        assertEquals(
            StorageRootType.OTG,
            DeviceStorageVolumeProvider.classifyRemovableVolumeType("", "/mnt/media_rw/usbdisk1")
        )
        assertEquals(
            StorageRootType.SD_CARD,
            DeviceStorageVolumeProvider.classifyRemovableVolumeType("SD card", "/storage/9016-4EF8")
        )
    }

    // -------------------------------------------------------------------------
    // Multi-root containment, traversal, sibling-prefix, symlink & root guards
    // -------------------------------------------------------------------------

    @Test
    fun multiRootContainment_allowsFilesInsideRootAAndRootBAndResolvesOwningRoot() {
        val rootA = tempFolder.newFolder("rootA").canonicalFile
        val rootB = tempFolder.newFolder("rootB").canonicalFile
        val fileA = File(rootA, "docs/report.txt").apply {
            parentFile?.mkdirs()
            writeText("alpha", Charsets.UTF_8)
        }
        val fileB = File(rootB, "DCIM/photo.jpg").apply {
            parentFile?.mkdirs()
            writeText("beta", Charsets.UTF_8)
        }
        val roots = listOf(rootA, rootB)

        assertEquals(fileA.canonicalFile, WorkspaceFileOps.ensureContained(roots, fileA))
        assertEquals(fileB.canonicalFile, WorkspaceFileOps.ensureContained(roots, fileB))
        assertEquals(rootA, WorkspaceFileOps.resolveAllowedRoot(roots, fileA))
        assertEquals(rootB, WorkspaceFileOps.resolveAllowedRoot(roots, fileB))
        assertTrue(WorkspaceFileOps.isFileContained(roots, fileA))
        assertTrue(WorkspaceFileOps.isFileContained(roots, fileB))
        assertTrue(WorkspaceFileOps.isFileContained(roots, rootA))
        assertTrue(WorkspaceFileOps.isFileContained(roots, rootB))
    }

    @Test
    fun multiRootContainment_rejectsParentTraversalAndOutsidePaths() {
        val rootA = tempFolder.newFolder("allowed_a").canonicalFile
        val rootB = tempFolder.newFolder("allowed_b").canonicalFile
        val outside = tempFolder.newFolder("outside_secret").canonicalFile
        val outsideFile = File(outside, "creds.txt").apply { writeText("secret", Charsets.UTF_8) }
        val roots = listOf(rootA, rootB)

        val traversalToOutside = File(rootA, "../outside_secret/creds.txt")
        assertThrowsSecurity("dot-dot traversal outside allowed roots") {
            WorkspaceFileOps.ensureContained(roots, traversalToOutside)
        }
        assertFalse(WorkspaceFileOps.isFileContained(roots, traversalToOutside))

        // Even a ../ segment that would land inside another allowed root is rejected.
        val traversalAcrossRoots = File(rootA, "../allowed_b/note.txt")
        assertThrowsSecurity("dot-dot traversal across roots") {
            WorkspaceFileOps.ensureContained(roots, traversalAcrossRoots)
        }
        assertThrowsSecurity("resolveNoFollowContained rejects dot-dot") {
            WorkspaceFileOps.resolveNoFollowContained(roots, traversalAcrossRoots.path)
        }

        // Direct outside path and null-byte paths are rejected.
        assertThrowsSecurity("direct path outside all roots") {
            WorkspaceFileOps.ensureContained(roots, outsideFile)
        }
        assertFalse(WorkspaceFileOps.isFileContained(roots, outsideFile))

        assertThrowsSecurity("null byte in path") {
            WorkspaceFileOps.ensureContained(roots, File("${rootA.path}${File.separator}bad\u0000.txt"))
        }
        assertThrowsSecurity("empty allowed roots") {
            WorkspaceFileOps.ensureContained(emptyList(), File(rootA, "a.txt"))
        }
    }

    @Test
    fun multiRootContainment_rejectsSiblingPrefixTrapRootVsRoot2() {
        val root = tempFolder.newFolder("root").canonicalFile
        val root2 = tempFolder.newFolder("root2").canonicalFile
        val insideRoot = File(root, "ok.txt").apply { writeText("allowed", Charsets.UTF_8) }
        val insideRoot2 = File(root2, "trap.txt").apply { writeText("forbidden", Charsets.UTF_8) }

        val allowed = listOf(root)
        assertTrue(WorkspaceFileOps.isFileContained(allowed, insideRoot))
        assertFalse(
            "Sibling directory /root2 must NOT match /root prefix",
            WorkspaceFileOps.isFileContained(allowed, root2)
        )
        assertFalse(
            "File inside /root2 must NOT match /root prefix",
            WorkspaceFileOps.isFileContained(allowed, insideRoot2)
        )
        assertThrowsSecurity("sibling prefix trap /root2") {
            WorkspaceFileOps.ensureContained(allowed, insideRoot2)
        }
        assertThrowsSecurity("resolveNoFollowContained sibling prefix trap /root2") {
            WorkspaceFileOps.resolveNoFollowContained(allowed, insideRoot2.path)
        }
    }

    @Test
    fun multiRootContainment_rejectsSymlinkEscapeAndProtectsRootsFromDeleteAndRename() {
        val rootA = tempFolder.newFolder("guard_root_a").canonicalFile
        val rootB = tempFolder.newFolder("guard_root_b").canonicalFile
        val nestedRoot = File(rootA, "sub/nested_root").apply { mkdirs() }.canonicalFile
        val regularFile = File(rootA, "regular.txt").apply { writeText("ok", Charsets.UTF_8) }
        val roots = listOf(rootA, rootB, nestedRoot)

        // Root protection covers every registered root AND ancestors of nested roots, not regular files.
        assertTrue(WorkspaceFileOps.isProtectedRoot(rootA, roots))
        assertTrue(WorkspaceFileOps.isProtectedRoot(rootB, roots))
        assertTrue(WorkspaceFileOps.isProtectedRoot(nestedRoot, roots))
        assertTrue(WorkspaceFileOps.isProtectedRoot(File(rootA, "sub"), roots))
        assertFalse(WorkspaceFileOps.isProtectedRoot(regularFile, roots))

        assertThrowsSecurity("cannot delete rootA") {
            WorkspaceFileOps.deleteRecursivelyContained(roots, rootA)
        }
        assertThrowsSecurity("cannot delete rootB") {
            WorkspaceFileOps.deleteRecursivelyContained(roots, rootB)
        }
        assertThrowsSecurity("cannot delete ancestor of nested root") {
            WorkspaceFileOps.deleteRecursivelyContained(roots, File(rootA, "sub"))
        }
        assertTrue(rootA.exists())
        assertTrue(rootB.exists())
        assertTrue(nestedRoot.exists())

        // Verify FilesRepository blocks rename/move/delete of ANY protected root.
        val repoSource = File(
            resolveRepoRoot(),
            "app-files/src/main/java/team/pharos/files/data/FilesRepository.kt"
        ).readText(Charsets.UTF_8)
        assertTrue(
            "FilesRepository.renameEntry must guard protected roots",
            repoSource.contains("Cannot rename storage root")
        )
        assertTrue(
            "FilesRepository.moveEntries must guard protected roots",
            repoSource.contains("Cannot move storage root")
        )
        assertTrue(
            "FilesRepository.deleteEntries must guard protected roots",
            repoSource.contains("Cannot delete storage root")
        )

        // Symlink escape guard (runs on hosts supporting symlinks).
        val outside = tempFolder.newFolder("symlink_outside").canonicalFile
        val secret = File(outside, "secret.txt").apply { writeText("classified", Charsets.UTF_8) }
        val escapeLink = File(rootA, "escape_link")
        assumeTrue("Host OS does not allow symlink creation", tryCreateSymlink(escapeLink, outside))

        assertThrowsSecurity("symlink to outside dir rejected by ensureContained") {
            WorkspaceFileOps.ensureContained(roots, escapeLink)
        }
        assertThrowsSecurity("file through symlink segment rejected by ensureContained") {
            WorkspaceFileOps.ensureContained(roots, File(escapeLink, secret.name))
        }
        assertFalse(WorkspaceFileOps.isFileContained(roots, File(escapeLink, secret.name)))

        // Deleting the symlink itself unlinks only the link without touching outside target.
        val unlinked = WorkspaceFileOps.deleteRecursivelyContained(roots, escapeLink)
        assertTrue(unlinked)
        assertFalse(Files.exists(escapeLink.toPath(), LinkOption.NOFOLLOW_LINKS))
        assertTrue(secret.exists())
        assertEquals("classified", secret.readText(Charsets.UTF_8))
    }

    @Test
    fun multiRootOps_supportsCrossRootCopyAndBoundedRecentWalkAndDefaultRoot() {
        val sandboxRoot = tempFolder.newFolder("sandbox_root").canonicalFile
        val internalRoot = tempFolder.newFolder("internal_root").canonicalFile
        val roots = listOf(sandboxRoot, internalRoot)

        // Cross-root directory copy from internalRoot into sandboxRoot.
        val sourceDir = File(internalRoot, "Camera").apply { mkdirs() }
        val nestedDir = File(sourceDir, "2026").apply { mkdirs() }
        File(sourceDir, "a.jpg").writeText("img-a", Charsets.UTF_8)
        File(nestedDir, "b.jpg").writeText("img-b", Charsets.UTF_8)
        val stagingDest = File(sandboxRoot, "CopiedCamera").apply { mkdirs() }

        WorkspaceFileOps.copyDirectoryContents(roots, sourceDir, stagingDest)
        assertEquals("img-a", File(stagingDest, "a.jpg").readText(Charsets.UTF_8))
        assertEquals("img-b", File(stagingDest, "2026/b.jpg").readText(Charsets.UTF_8))

        // Recent regular file walker: skips Android/data, Android/obb, .thumbnails, .trash, lost+found & hidden.
        val skippedDirs = listOf(
            File(internalRoot, "Android/data/pkg"),
            File(internalRoot, "Android/obb/pkg"),
            File(internalRoot, ".thumbnails"),
            File(internalRoot, ".trash"),
            File(internalRoot, ".Trash"),
            File(internalRoot, "lost+found")
        )
        skippedDirs.forEachIndexed { idx, dir ->
            dir.mkdirs()
            File(dir, "skip_$idx.tmp").apply {
                writeText("skip", Charsets.UTF_8)
                setLastModified(9_000_000_000L + idx * 1000L)
            }
        }
        val hiddenFile = File(internalRoot, ".secret.txt").apply {
            writeText("hidden", Charsets.UTF_8)
            setLastModified(8_000_000_000L)
        }
        val olderFile = File(sandboxRoot, "older.pdf").apply {
            writeText("old", Charsets.UTF_8)
            setLastModified(1_000_000_000L)
        }
        val newerFile = File(internalRoot, "newer.pdf").apply {
            writeText("new", Charsets.UTF_8)
            setLastModified(5_000_000_000L)
        }

        val recent = WorkspaceFileOps.walkRecentRegularFiles(
            allowedRoots = roots,
            startRoots = roots,
            limit = 20,
            showHidden = false
        )
        val recentPaths = recent.map { it.canonicalPath }
        assertTrue(newerFile.canonicalPath in recentPaths)
        assertTrue(olderFile.canonicalPath in recentPaths)
        assertFalse(hiddenFile.canonicalPath in recentPaths)
        assertTrue(
            "Skipped system/cache/trash dirs must not appear in recents",
            recent.none { it.name.startsWith("skip_") }
        )
        assertTrue(
            "Newer file must precede older file",
            recentPaths.indexOf(newerFile.canonicalPath) < recentPaths.indexOf(olderFile.canonicalPath)
        )

        val recentWithHidden = WorkspaceFileOps.walkRecentRegularFiles(
            allowedRoots = roots,
            startRoots = roots,
            limit = 20,
            showHidden = true
        )
        assertTrue(hiddenFile.canonicalPath in recentWithHidden.map { it.canonicalPath })
        assertTrue(
            "System skipped dirs must stay excluded even with showHidden=true",
            recentWithHidden.none { it.name.startsWith("skip_") }
        )

        // Effective default root picks primary readable INTERNAL root, otherwise falls back to sandbox.
        val internalModel = StorageRoot(
            id = DeviceStorageVolumeProvider.ROOT_ID_INTERNAL,
            label = "Phone storage",
            rootPath = internalRoot.path,
            type = StorageRootType.INTERNAL,
            isPrimary = true
        )
        val sandboxModel = StorageRoot(
            id = DeviceStorageVolumeProvider.ROOT_ID_SANDBOX,
            label = "App storage",
            rootPath = sandboxRoot.path,
            type = StorageRootType.SANDBOX
        )
        assertEquals(
            internalRoot.canonicalPath,
            FilesRepository.resolveEffectiveDefaultRoot(listOf(sandboxModel, internalModel), sandboxRoot.path)
        )
        assertEquals(
            sandboxRoot.path,
            FilesRepository.resolveEffectiveDefaultRoot(listOf(sandboxModel), sandboxRoot.path)
        )
        assertEquals(
            sandboxRoot.path,
            FilesRepository.resolveEffectiveDefaultRoot(
                listOf(internalModel.copy(rootPath = File(internalRoot, "does_not_exist").path)),
                sandboxRoot.path
            )
        )
    }

    @Test
    fun uiStateAndModels_preserveBackwardCompatibleMultiRootDefaults() {
        val state = FilesUiState()
        assertEquals(StorageAccessStatus.SAF_OR_SANDBOX_ONLY, state.storageAccessStatus)
        assertTrue(state.storageRoots.isEmpty())
        assertEquals("sandbox", state.activeRootId)
        assertTrue(state.recentFiles.isEmpty())
        assertEquals(RecentMediaFilter.ALL, state.recentFilter)
        assertFalse(state.allFilesOnboardingDismissed)
        assertFalse(state.showTrashView)
        assertFalse(state.isDrawerOpen)

        val tab = FileTab(id = "t1", title = "Home", directoryPath = "/tmp")
        assertEquals("sandbox", tab.rootId)
    }

    // -------------------------------------------------------------------------
    // Static manifest guard across ALL app-* modules
    // -------------------------------------------------------------------------

    @Test
    fun staticManifestGuard_onlyAppFilesDeclaresOptionalManageExternalStorage() {
        val repoRoot = resolveRepoRoot()
        val appDirs = repoRoot.listFiles { file ->
            file.isDirectory && file.name.startsWith("app-")
        }?.sortedBy { it.name }.orEmpty()

        val expectedOtherApps = setOf(
            "app-calendar",
            "app-clock",
            "app-contacts",
            "app-dialer",
            "app-messages",
            "app-notes",
            "app-suite"
        )
        val foundNames = appDirs.map { it.name }.toSet()
        assertTrue("app-files module missing under ${repoRoot.path}", "app-files" in foundNames)
        assertTrue(
            "Expected all sibling app-* modules to be checked; missing=${expectedOtherApps - foundNames}",
            foundNames.containsAll(expectedOtherApps)
        )

        val appFilesManifest = File(repoRoot, "app-files/src/main/AndroidManifest.xml")
        assertTrue("Missing app-files main manifest", appFilesManifest.isFile)
        val appFilesDoc = parseXml(appFilesManifest)
        val appFilesPerms = collectUsesPermissions(appFilesDoc)

        assertTrue(
            "app-files/src/main/AndroidManifest.xml must declare optional MANAGE_EXTERNAL_STORAGE",
            MANAGE_EXTERNAL_STORAGE in appFilesPerms
        )
        assertEquals(
            "READ_EXTERNAL_STORAGE in app-files must be capped to maxSdkVersion=32",
            "32",
            findPermissionMaxSdk(appFilesDoc, "android.permission.READ_EXTERNAL_STORAGE")
        )
        assertEquals(
            "WRITE_EXTERNAL_STORAGE in app-files must be capped to maxSdkVersion=29",
            "29",
            findPermissionMaxSdk(appFilesDoc, "android.permission.WRITE_EXTERNAL_STORAGE")
        )
        val globallyForbiddenMainPerms = setOf(
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE",
            "android.permission.USE_EXACT_ALARM"
        )
        assertTrue(
            "app-files/src/main/AndroidManifest.xml must not declare $globallyForbiddenMainPerms",
            appFilesPerms.intersect(globallyForbiddenMainPerms).isEmpty()
        )

        val violatingApps = mutableListOf<String>()
        for (appDir in appDirs) {
            if (appDir.name == "app-files") continue
            val manifest = File(appDir, "src/main/AndroidManifest.xml")
            assertTrue("Missing main manifest for ${appDir.name}", manifest.isFile)
            val perms = collectUsesPermissions(parseXml(manifest))
            if (MANAGE_EXTERNAL_STORAGE in perms) {
                violatingApps.add("${appDir.name}: declares $MANAGE_EXTERNAL_STORAGE")
            }
            val badGlobal = perms.intersect(setOf("android.permission.INTERNET", "android.permission.USE_EXACT_ALARM"))
            if (badGlobal.isNotEmpty()) {
                violatingApps.add("${appDir.name}: declares forbidden $badGlobal")
            }
        }
        assertTrue(
            "No app-* module other than app-files may declare MANAGE_EXTERNAL_STORAGE: $violatingApps",
            violatingApps.isEmpty()
        )
    }

    private fun resolveRepoRoot(): File {
        val candidates = listOf(
            File("."),
            File(".."),
            File("../..")
        ).map { it.canonicalFile }
        return candidates.firstOrNull { dir ->
            File(dir, "app-files/src/main/AndroidManifest.xml").isFile &&
                File(dir, "settings.gradle").isFile
        } ?: error("Unable to locate repository root from ${File(".").canonicalPath}")
    }

    private fun collectUsesPermissions(document: Document): Set<String> {
        val result = linkedSetOf<String>()
        val nodes = document.getElementsByTagName("uses-permission")
        for (i in 0 until nodes.length) {
            val element = nodes.item(i) as? Element ?: continue
            val name = element.getAttributeNS(ANDROID_NS, "name")
            if (name.isNotBlank()) result.add(name)
        }
        return result
    }

    private fun findPermissionMaxSdk(document: Document, permissionName: String): String? {
        val nodes = document.getElementsByTagName("uses-permission")
        for (i in 0 until nodes.length) {
            val element = nodes.item(i) as? Element ?: continue
            if (element.getAttributeNS(ANDROID_NS, "name") == permissionName) {
                return element.getAttributeNS(ANDROID_NS, "maxSdkVersion")
            }
        }
        return null
    }

    private fun parseXml(file: File): Document {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        }
        return factory.newDocumentBuilder().parse(file)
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

    private fun assertThrowsSecurity(context: String, block: () -> Unit) {
        try {
            block()
            fail("Expected SecurityException for $context")
        } catch (_: SecurityException) {
            // Expected.
        }
    }

    private companion object {
        const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
        const val MANAGE_EXTERNAL_STORAGE = "android.permission.MANAGE_EXTERNAL_STORAGE"
    }
}
