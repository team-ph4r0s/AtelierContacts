package team.pharos.files

import java.io.File
import java.io.IOException
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.w3c.dom.Document
import org.w3c.dom.Element
import team.pharos.files.data.FilesRepository
import team.pharos.files.data.FilesTrashManager
import team.pharos.files.ui.QuickPreviewKind
import team.pharos.files.ui.shouldDecodeImagePreviewInProcess

class FilesA2RegressionTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun filePathsXml_declaresExternalStorageAndKeepsScopedWorkspaceAndSharedCacheOnly() {
        val xmlFile = resolveFilesFile(
            "src/main/res/xml/file_paths.xml",
            "app-files/src/main/res/xml/file_paths.xml"
        )
        val rawXml = xmlFile.readText(Charsets.UTF_8)
        assertFalse(
            "file_paths.xml must never declare <root-path>",
            Regex("""<root-path\b""", RegexOption.IGNORE_CASE).containsMatchIn(rawXml)
        )
        assertFalse(
            "file_paths.xml must never declare <files-path path=\".\">",
            Regex("""<files-path\b[^>]*\bpath\s*=\s*"\.""", RegexOption.IGNORE_CASE).containsMatchIn(rawXml)
        )

        val document = parseXml(xmlFile)
        val rootPathNodes = document.getElementsByTagName("root-path")
        assertEquals("Zero <root-path> entries allowed", 0, rootPathNodes.length)

        val externalPaths = collectPathEntries(document, "external-path")
        assertTrue(
            "file_paths.xml must declare <external-path name=\"external_storage\" path=\".\" />",
            ("external_storage" to ".") in externalPaths
        )

        val filesPaths = collectPathEntries(document, "files-path")
        assertTrue(
            "file_paths.xml must keep <files-path name=\"workspace_files\" path=\"workspace/\" />",
            ("workspace_files" to "workspace/") in filesPaths
        )
        assertTrue(
            "file_paths.xml must not expose '.' or './' under <files-path>",
            filesPaths.none { (_, path) -> path == "." || path == "./" || path.isBlank() }
        )

        val cachePaths = collectPathEntries(document, "cache-path")
        assertTrue(
            "file_paths.xml must keep <cache-path name=\"shared_files\" path=\"shared/\" />",
            ("shared_files" to "shared/") in cachePaths
        )
    }

    @Test
    fun filesRepositoryExternalHandoff_stagesReadOnlyCopyUnderSharedCacheAndGuardsSpace() {
        val sdRoot = tempFolder.newFolder("removable_sd")
        val cacheDir = tempFolder.newFolder("app_cache")
        val payload = "Pharos SD/OTG handoff payload".toByteArray(Charsets.UTF_8)
        val sourceFile = File(sdRoot, "photo.jpg").apply { writeBytes(payload) }

        val now = 1_700_000_000_000L
        val staleSlot = File(cacheDir, "shared/ext_handoff/stale-slot").apply { mkdirs() }
        val staleFile = File(staleSlot, "old.pdf").apply {
            writeBytes("old".toByteArray(Charsets.UTF_8))
            setLastModified(now - FilesRepository.EXT_HANDOFF_TTL_MILLIS - 60_000L)
        }
        staleSlot.setLastModified(now - FilesRepository.EXT_HANDOFF_TTL_MILLIS - 60_000L)

        try {
            var stagedSeen: File? = null
            val resolvedUri = FilesRepository.resolveShareableTarget(
                path = sourceFile.path,
                allowedRoots = listOf(sdRoot),
                cacheDir = cacheDir,
                uriResolver = { target ->
                    if (target.canonicalFile == sourceFile.canonicalFile) {
                        throw IllegalArgumentException("Simulated volume outside FileProvider external-path")
                    }
                    stagedSeen = target
                    val slotDirName = requireNotNull(target.parentFile) {
                        "Staged target must have a parent slot directory"
                    }.name
                    "content://team.pharos.files.fileprovider/shared_files/ext_handoff/$slotDirName/${target.name}"
                },
                nowMillis = now,
                usableSpaceProvider = { payload.size.toLong() + FilesRepository.EXT_HANDOFF_SPACE_HEADROOM_BYTES }
            )

            assertTrue(resolvedUri.startsWith("content://team.pharos.files.fileprovider/shared_files/ext_handoff/"))
            val staged = stagedSeen ?: error("Expected fallback to stage a copy under cacheDir/shared/ext_handoff")
            assertTrue("Staged file must exist", staged.isFile)
            assertArrayEquals(payload, staged.readBytes())
            assertFalse("Stale handoff file older than 15 minutes must be swept", staleFile.exists())
            val sharedCacheCanonical = File(cacheDir, "shared/ext_handoff").canonicalPath
            assertTrue(
                "Staged file must live inside cacheDir/shared/ext_handoff",
                staged.canonicalPath.startsWith(sharedCacheCanonical + File.separator)
            )

            assertFalse(
                "Insufficient cache headroom must be rejected",
                FilesRepository.hasSufficientHandoffSpace(
                    usableSpaceBytes = FilesRepository.EXT_HANDOFF_SPACE_HEADROOM_BYTES,
                    requiredBytes = 1024L
                )
            )
            try {
                FilesRepository.stageExternalHandoffFile(
                    sourceFile = sourceFile,
                    cacheDir = cacheDir,
                    nowMillis = now,
                    usableSpaceProvider = { FilesRepository.EXT_HANDOFF_SPACE_HEADROOM_BYTES }
                )
                fail("Expected IOException when cacheDir usableSpace is below size + 4 MiB headroom")
            } catch (expected: IOException) {
                assertTrue(expected.message.orEmpty().contains("Insufficient", ignoreCase = true))
            }
        } finally {
            restoreWritabilityRecursively(cacheDir)
        }
    }

    @Test
    fun filesTrashManager_rejectsCrossVolumeFallbackWhenSpaceInsufficientAndPreservesSource() {
        val reserve = FilesTrashManager.CROSS_VOLUME_SPACE_RESERVE_BYTES
        assertEquals(4L * 1024L * 1024L, reserve)

        assertTrue(FilesTrashManager.hasSufficientCrossVolumeSpace(reserve + 512L, 512L))
        assertFalse(FilesTrashManager.hasSufficientCrossVolumeSpace(reserve + 511L, 512L))
        assertFalse(FilesTrashManager.hasSufficientCrossVolumeSpace(0L, 1L))
        assertFalse(FilesTrashManager.hasSufficientCrossVolumeSpace(-1L, 0L))
        assertFalse(FilesTrashManager.hasSufficientCrossVolumeSpace(Long.MAX_VALUE, Long.MAX_VALUE))

        val rootDir = tempFolder.newFolder("external_root")
        val trashDir = tempFolder.newFolder("app_trash")
        val fileBytes = ByteArray(8_192) { index -> (index and 0xFF).toByte() }
        val sourceFile = File(rootDir, "report.pdf").apply { writeBytes(fileBytes) }

        val lowSpaceManager = FilesTrashManager.createForTest(
            trashBaseDir = trashDir,
            usableSpaceProvider = { fileBytes.size.toLong() + reserve - 1L },
            directMoveAttempt = { _, _ -> false }
        )

        try {
            lowSpaceManager.moveToTrash(source = sourceFile, allowedRoots = listOf(rootDir))
            fail("Expected IOException when cross-volume trash space is below requiredBytes + 4 MiB")
        } catch (expected: IOException) {
            assertTrue(
                "Error message should indicate insufficient storage space: ${expected.message}",
                expected.message.orEmpty().contains("Insufficient storage space", ignoreCase = true)
            )
        }

        assertTrue("Source file must remain intact on insufficient trash space", sourceFile.isFile)
        assertArrayEquals(fileBytes, sourceFile.readBytes())
        assertTrue("Trash manifest must stay empty after rejected move", lowSpaceManager.listTrash().isEmpty())

        val nestedDir = File(rootDir, "album").apply { mkdirs() }
        File(nestedDir, "a.bin").writeBytes(ByteArray(4_096) { 1 })
        File(nestedDir, "b.bin").writeBytes(ByteArray(2_048) { 2 })
        assertEquals(6_144L, FilesTrashManager.computeSourceSizeBytes(rootDir, nestedDir))

        val enoughSpaceManager = FilesTrashManager.createForTest(
            trashBaseDir = trashDir,
            usableSpaceProvider = { 6_144L + reserve },
            directMoveAttempt = { _, _ -> false }
        )
        val trashedDirEntry = enoughSpaceManager.moveToTrash(source = nestedDir, allowedRoots = listOf(rootDir))
        assertFalse("Nested source directory should be moved into trash", nestedDir.exists())
        assertTrue(trashedDirEntry.isDirectory)
        assertEquals(6_144L, trashedDirEntry.sizeBytes)

        val sameVolumeZeroSpaceManager = FilesTrashManager.createForTest(
            trashBaseDir = trashDir,
            usableSpaceProvider = { 0L }
        )
        val sameVolumeEntry = sameVolumeZeroSpaceManager.moveToTrash(source = sourceFile, allowedRoots = listOf(rootDir))
        assertFalse("Same-volume direct rename should still succeed without copy space", sourceFile.exists())
        assertEquals("report.pdf", sameVolumeEntry.originalName)
    }

    @Test
    fun arcaOnlyPreviewGuard_blocksInProcessBitmapAndExifDecodeWhenArcaOnlyEnabled() {
        assertFalse(shouldDecodeImagePreviewInProcess(QuickPreviewKind.IMAGE, openFilesOnlyInArca = true))
        assertTrue(shouldDecodeImagePreviewInProcess(QuickPreviewKind.IMAGE, openFilesOnlyInArca = false))
        assertFalse(shouldDecodeImagePreviewInProcess(QuickPreviewKind.TEXT, openFilesOnlyInArca = true))
        assertFalse(shouldDecodeImagePreviewInProcess(QuickPreviewKind.TEXT, openFilesOnlyInArca = false))
        assertFalse(shouldDecodeImagePreviewInProcess(QuickPreviewKind.UNSUPPORTED, openFilesOnlyInArca = true))
        assertFalse(shouldDecodeImagePreviewInProcess(QuickPreviewKind.UNSUPPORTED, openFilesOnlyInArca = false))

        val previewSource = resolveFilesFile(
            "src/main/java/team/pharos/files/ui/FilesQuickPreviewSheet.kt",
            "app-files/src/main/java/team/pharos/files/ui/FilesQuickPreviewSheet.kt"
        ).readText(Charsets.UTF_8)

        assertTrue(
            "FilesQuickPreviewSheet must default openFilesOnlyInArca = true",
            Regex("""openFilesOnlyInArca\s*:\s*Boolean\s*=\s*true""").containsMatchIn(previewSource)
        )
        assertTrue(
            "FilesQuickPreviewSheet must gate image LaunchedEffect with shouldDecodeImagePreviewInProcess",
            previewSource.contains("if (!shouldDecodeImagePreviewInProcess(previewKind, openFilesOnlyInArca))")
        )
        assertTrue(
            "FilesQuickPreviewSheet must pass allowInProcessDecode = !openFilesOnlyInArca into decodeDownsampledPreviewBitmap",
            previewSource.contains("allowInProcessDecode = !openFilesOnlyInArca")
        )
        assertTrue(
            "FilesQuickPreviewSheet must render ArcaSafeImageMetadataCard when openFilesOnlyInArca is true",
            previewSource.contains("ArcaSafeImageMetadataCard(")
        )

        val decodeFnBody = extractFunctionBody(previewSource, "private fun decodeDownsampledPreviewBitmap(")
        val guardIndex = decodeFnBody.indexOf("if (!allowInProcessDecode) return null")
        val bitmapIndex = decodeFnBody.indexOf("BitmapFactory.")
        assertTrue("decodeDownsampledPreviewBitmap must short-circuit when allowInProcessDecode is false", guardIndex >= 0)
        assertTrue("BitmapFactory call must only occur after allowInProcessDecode guard", bitmapIndex > guardIndex)

        val exifHelperCalls = Regex("""applyPreviewExifOrientation\s*\(""").findAll(previewSource).count()
        assertEquals(
            "applyPreviewExifOrientation (ExifInterface) must only be declared once and called from gated decodeDownsampledPreviewBitmap",
            2,
            exifHelperCalls
        )
        assertTrue(
            "decodeDownsampledPreviewBitmap must be the sole caller of applyPreviewExifOrientation",
            decodeFnBody.contains("applyPreviewExifOrientation(")
        )

        val browserSource = resolveFilesFile(
            "src/main/java/team/pharos/files/ui/FilesBrowserScreen.kt",
            "app-files/src/main/java/team/pharos/files/ui/FilesBrowserScreen.kt"
        ).readText(Charsets.UTF_8)

        assertTrue(
            "FilesBrowserScreen must forward uiState.openFilesOnlyInArca into FilesQuickPreviewSheet",
            Regex("""FilesQuickPreviewSheet\s*\([^)]*openFilesOnlyInArca\s*=\s*uiState\.openFilesOnlyInArca""", RegexOption.DOT_MATCHES_ALL)
                .containsMatchIn(browserSource)
        )
        assertFalse(
            "FilesBrowserScreen must not decode images via BitmapFactory directly",
            browserSource.contains("BitmapFactory")
        )
        assertFalse(
            "FilesBrowserScreen must not parse EXIF via ExifInterface directly",
            browserSource.contains("ExifInterface")
        )
    }

    @Test
    fun appFilesStrings_containZeroSafOrSafeRustWasmJargon() {
        val stringFiles = listOf(
            resolveFilesFile("src/main/res/values/strings.xml", "app-files/src/main/res/values/strings.xml"),
            resolveFilesFile("src/main/res/values-ru/strings.xml", "app-files/src/main/res/values-ru/strings.xml")
        )
        val forbiddenPatterns = listOf(
            Regex("""\(SAF\)""", RegexOption.IGNORE_CASE),
            Regex("""Safe\s+Rust\s*\+\s*Wasm""", RegexOption.IGNORE_CASE),
            Regex("""\bWasm\b""", RegexOption.IGNORE_CASE)
        )

        val offenders = mutableListOf<String>()
        for (file in stringFiles) {
            val entries = extractStringMap(file)
            assertTrue("Expected non-empty strings in ${file.path}", entries.isNotEmpty())
            for ((key, value) in entries) {
                for (pattern in forbiddenPatterns) {
                    val match = pattern.find(value)
                    if (match != null) {
                        offenders.add("${file.parentFile?.name.orEmpty()}/${file.name} [$key]: '${match.value}'")
                    }
                }
            }
        }

        assertTrue(
            "Found forbidden technical jargon in app-files strings.xml: $offenders",
            offenders.isEmpty()
        )
    }

    @Test
    fun trashScreen_rendersSingleTopBarWithoutDuplicateStackedHeader() {
        val navSource = resolveFilesFile(
            "src/main/java/team/pharos/files/ui/PharosFilesNav.kt",
            "app-files/src/main/java/team/pharos/files/ui/PharosFilesNav.kt"
        ).readText(Charsets.UTF_8)
        val trashSource = resolveFilesFile(
            "src/main/java/team/pharos/files/ui/FilesTrashScreen.kt",
            "app-files/src/main/java/team/pharos/files/ui/FilesTrashScreen.kt"
        ).readText(Charsets.UTF_8)
        val browserSource = resolveFilesFile(
            "src/main/java/team/pharos/files/ui/FilesBrowserScreen.kt",
            "app-files/src/main/java/team/pharos/files/ui/FilesBrowserScreen.kt"
        ).readText(Charsets.UTF_8)

        assertTrue(
            "PharosFilesNav must compute isTrashOpen for BROWSE + showTrashView",
            Regex("""val\s+isTrashOpen\s*=\s*isBrowseTab\s*&&\s*uiState\.showTrashView""")
                .containsMatchIn(navSource)
        )
        assertTrue(
            "PharosFilesNav must suppress scaffold topBar when isTrashOpen is true",
            Regex("""isLiveVaultOpen\s*\|\|\s*isTrashOpen\s*->\s*Unit""")
                .containsMatchIn(navSource)
        )
        assertFalse(
            "PharosFilesNav topBarTitle must not duplicate trash title when showTrashView is true",
            Regex("""uiState\.showTrashView\s*->\s*trashLabel""").containsMatchIn(navSource)
        )

        val trashTopBarInvocations = Regex("""\bTrashTopBar\s*\(""").findAll(trashSource).count()
        assertEquals(
            "FilesTrashScreen.kt must declare and invoke TrashTopBar exactly once",
            2,
            trashTopBarInvocations
        )
        assertFalse(
            "FilesTrashScreen.kt must not stack PharosTopBar or FilesBrowseTopBar on top of TrashTopBar",
            trashSource.contains("PharosTopBar(") || trashSource.contains("FilesBrowseTopBar(")
        )
        assertTrue(
            "FilesBrowserScreen.kt must render FilesTrashScreen when uiState.showTrashView is true",
            Regex("""if\s*\(\s*uiState\.showTrashView\s*\)\s*\{\s*FilesTrashScreen\s*\(""", RegexOption.DOT_MATCHES_ALL)
                .containsMatchIn(browserSource)
        )
        assertFalse(
            "FilesBrowserScreen.kt must not render an extra FilesBrowseTopBar or PharosTopBar",
            browserSource.contains("FilesBrowseTopBar(") || browserSource.contains("PharosTopBar(")
        )

        val tabCloseMatch = Regex("""private\s+val\s+TabCloseTouchTargetSize\s*=\s*(\d+)\.dp""").find(browserSource)
        assertTrue("Expected TabCloseTouchTargetSize in FilesBrowserScreen.kt", tabCloseMatch != null)
        assertTrue(
            "Tab close button hit target must be >= 44.dp",
            tabCloseMatch!!.groupValues[1].toInt() >= 44
        )
    }

    private fun restoreWritabilityRecursively(dir: File) {
        if (!dir.exists()) return
        dir.walkBottomUp().forEach { file ->
            file.setWritable(true, false)
        }
    }

    private fun collectPathEntries(document: Document, tagName: String): List<Pair<String, String>> {
        val nodes = document.getElementsByTagName(tagName)
        val result = mutableListOf<Pair<String, String>>()
        for (i in 0 until nodes.length) {
            val element = nodes.item(i) as? Element ?: continue
            result.add(element.getAttribute("name") to element.getAttribute("path"))
        }
        return result
    }

    private fun extractStringMap(xmlFile: File): Map<String, String> {
        val document = parseXml(xmlFile)
        val nodes = document.getElementsByTagName("string")
        val map = linkedMapOf<String, String>()
        for (i in 0 until nodes.length) {
            val element = nodes.item(i) as? Element ?: continue
            val name = element.getAttribute("name")
            if (name.isNotBlank()) {
                map[name] = element.textContent.orEmpty()
            }
        }
        return map
    }

    private fun extractFunctionBody(source: String, signaturePrefix: String): String {
        val start = source.indexOf(signaturePrefix)
        assertTrue("Expected function signature '$signaturePrefix' not found", start >= 0)
        val openBrace = source.indexOf('{', start)
        assertTrue("Expected opening brace for '$signaturePrefix'", openBrace >= 0)
        var depth = 0
        var i = openBrace
        while (i < source.length) {
            when (source[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) {
                        return source.substring(openBrace, i + 1)
                    }
                }
            }
            i++
        }
        error("Unbalanced braces while extracting '$signaturePrefix'")
    }

    private fun resolveFilesFile(vararg candidates: String): File =
        candidates.map(::File).firstOrNull(File::exists)
            ?: error("None of the expected paths exist: ${candidates.joinToString()}")

    private fun parseXml(file: File): Document {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        }
        return factory.newDocumentBuilder().parse(file)
    }
}
