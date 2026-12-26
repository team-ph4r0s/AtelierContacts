package team.pharos.files

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.files.core.FileEntry
import team.pharos.files.core.FileSortBy
import team.pharos.files.core.FileSortDir
import team.pharos.files.core.FileTab
import team.pharos.files.core.SafRootBookmark
import team.pharos.files.ui.FilesUiState
import team.pharos.files.ui.PharosFilesTab
import team.pharos.sync.network.NetworkAuditEntry

class FilesPerformanceAndTabTest {

    @Test
    fun pharosFilesNav_usesPharosTabContainer() {
        val navFile = resolveSourceFile("ui/PharosFilesNav.kt")
        val sanitized = stripCommentsAndStrings(navFile.readText(Charsets.UTF_8))

        assertTrue(
            "PharosFilesNav.kt must call PharosTabContainer for animated tab transitions and state retention",
            Regex("""\bPharosTabContainer\s*\(""").containsMatchIn(sanitized)
        )
    }

    @Test
    fun pharosFilesNav_usesPharosOverlayHostForOverlays() {
        val navFile = resolveSourceFile("ui/PharosFilesNav.kt")
        val sanitized = stripCommentsAndStrings(navFile.readText(Charsets.UTF_8))
        val overlayArgLists = extractCallArgLists(sanitized, "PharosOverlayHost")

        assertTrue(
            "PharosFilesNav.kt must host overlays using PharosOverlayHost",
            overlayArgLists.isNotEmpty()
        )
        assertTrue(
            "PharosFilesNav.kt must host showAuditLog inside PharosOverlayHost",
            overlayArgLists.any { Regex("""\bshowAuditLog\b""").containsMatchIn(it) }
        )
        assertTrue(
            "PharosFilesNav.kt must host showHelpGuide inside PharosOverlayHost",
            overlayArgLists.any { Regex("""\bshowHelpGuide\b""").containsMatchIn(it) }
        )
    }

    @Test
    fun filesBrowserScreen_usesKeyedLazyItems() {
        assertScreenUsesKeyedLazyItems(
            relativePath = "ui/FilesBrowserScreen.kt",
            requireCollectionCall = true
        )
    }

    @Test
    fun vaultArchivesScreen_usesKeyedLazyItems() {
        assertScreenUsesKeyedLazyItems(
            relativePath = "ui/VaultArchivesScreen.kt",
            requireCollectionCall = true
        )
    }

    @Test
    fun filesUiState_defaultsMatchExpectedInitialState() {
        val state = FilesUiState()

        assertEquals(PharosFilesTab.BROWSE, state.activeTab)
        assertTrue(state.tabs.isEmpty())
        assertEquals(0, state.activeTabIndex)
        assertEquals("", state.workspaceRootPath)
        assertEquals("", state.currentDirectoryPath)
        assertTrue(state.currentEntries.isEmpty())
        assertEquals("", state.searchQuery)
        assertTrue(state.searchResults.isEmpty())
        assertEquals(FileSortBy.NAME, state.sortBy)
        assertEquals(FileSortDir.ASC, state.sortDir)
        assertFalse(state.useGridView)
        assertFalse(state.showHiddenFiles)
        assertTrue(state.selectedPaths.isEmpty())
        assertTrue(state.safRoots.isEmpty())
        assertTrue(state.vaultFiles.isEmpty())
        assertTrue(state.auditEntries.isEmpty())
        assertFalse(state.isBusy)
        assertNull(state.pendingSnackbarMessage)
        assertEquals(0, state.selectionCount)
        assertFalse(state.isAllSelected)
    }

    @Test
    fun filesUiState_immutableTabSwitchPreservesDirectorySearchAndSelection() {
        assertEquals(
            listOf(
                PharosFilesTab.BROWSE,
                PharosFilesTab.SEARCH,
                PharosFilesTab.VAULT,
                PharosFilesTab.SETTINGS
            ),
            PharosFilesTab.entries
        )

        val rootPath = "/storage/workspace"
        val currentDir = "/storage/workspace/projects/docs"
        val tab1 = FileTab(id = "tab-1", title = "Root", directoryPath = rootPath)
        val tab2 = FileTab(id = "tab-2", title = "Docs", directoryPath = currentDir)
        val docEntry = FileEntry(
            path = "$currentDir/spec.md",
            name = "spec.md",
            isDirectory = false,
            sizeBytes = 2048L,
            lastModifiedMillis = 1_750_000_000_000L,
            mimeType = "text/markdown"
        )
        val subFolder = FileEntry(
            path = "$currentDir/assets",
            name = "assets",
            isDirectory = true,
            sizeBytes = 0L,
            lastModifiedMillis = 1_750_000_001_000L,
            mimeType = "inode/directory",
            childCount = 4
        )
        val vaultEntry = FileEntry(
            path = "$rootPath/backup.phvault",
            name = "backup.phvault",
            isDirectory = false,
            sizeBytes = 8192L,
            lastModifiedMillis = 1_750_000_002_000L,
            mimeType = "application/octet-stream"
        )
        val safRoot = SafRootBookmark(
            uriString = "content://com.android.externalstorage.documents/tree/primary%3ADocuments",
            displayName = "Documents",
            canRead = true,
            canWrite = true
        )
        val auditEntry = NetworkAuditEntry(
            timestampMillis = 1_750_000_003_000L,
            method = "GET",
            host = "example.org",
            sanitizedPath = "/files",
            requestBytes = 0L,
            responseBytes = 512L,
            statusCode = 200,
            durationMs = 42L,
            providerType = "WEBDAV",
            blocked = false
        )

        val initialEntries = listOf(docEntry, subFolder)
        val initialSelection = setOf(docEntry.path)
        val initial = FilesUiState(
            activeTab = PharosFilesTab.BROWSE,
            tabs = listOf(tab1, tab2),
            activeTabIndex = 1,
            workspaceRootPath = rootPath,
            currentDirectoryPath = currentDir,
            currentEntries = initialEntries,
            searchQuery = "spec",
            searchResults = listOf(docEntry),
            sortBy = FileSortBy.MODIFIED,
            sortDir = FileSortDir.DESC,
            useGridView = true,
            showHiddenFiles = true,
            selectedPaths = initialSelection,
            safRoots = listOf(safRoot),
            vaultFiles = listOf(vaultEntry),
            auditEntries = listOf(auditEntry),
            isBusy = true,
            pendingSnackbarMessage = "Saved"
        )

        val switchedStates = PharosFilesTab.entries.map { tab ->
            initial.copy(activeTab = tab)
        }

        assertEquals(PharosFilesTab.BROWSE, initial.activeTab)
        for ((index, tab) in PharosFilesTab.entries.withIndex()) {
            val next = switchedStates[index]
            assertEquals(tab, next.activeTab)
            assertEquals(listOf(tab1, tab2), next.tabs)
            assertEquals(1, next.activeTabIndex)
            assertEquals(rootPath, next.workspaceRootPath)
            assertEquals(currentDir, next.currentDirectoryPath)
            assertEquals(initialEntries, next.currentEntries)
            assertEquals("spec", next.searchQuery)
            assertEquals(listOf(docEntry), next.searchResults)
            assertEquals(FileSortBy.MODIFIED, next.sortBy)
            assertEquals(FileSortDir.DESC, next.sortDir)
            assertTrue(next.useGridView)
            assertTrue(next.showHiddenFiles)
            assertEquals(initialSelection, next.selectedPaths)
            assertEquals(1, next.selectionCount)
            assertFalse(next.isAllSelected)
            assertEquals(listOf(safRoot), next.safRoots)
            assertEquals(listOf(vaultEntry), next.vaultFiles)
            assertEquals(listOf(auditEntry), next.auditEntries)
            assertTrue(next.isBusy)
            assertEquals("Saved", next.pendingSnackbarMessage)
            assertEquals(initial.copy(activeTab = tab), next)
        }

        val updatedSelection = initial.copy(selectedPaths = initial.selectedPaths + subFolder.path)
        assertEquals(setOf(docEntry.path), initial.selectedPaths)
        assertEquals(1, initial.selectionCount)
        assertFalse(initial.isAllSelected)
        assertEquals(2, updatedSelection.selectionCount)
        assertTrue(updatedSelection.isAllSelected)
    }

    @Test
    fun filesUiState_computedSelectionPropertiesReflectCurrentEntries() {
        val entryA = FileEntry(
            path = "/w/a.txt",
            name = "a.txt",
            isDirectory = false,
            sizeBytes = 10L,
            lastModifiedMillis = 100L,
            mimeType = "text/plain"
        )
        val entryB = FileEntry(
            path = "/w/b.txt",
            name = "b.txt",
            isDirectory = false,
            sizeBytes = 20L,
            lastModifiedMillis = 200L,
            mimeType = "text/plain"
        )

        val emptyWithSelection = FilesUiState(
            currentEntries = emptyList(),
            selectedPaths = setOf(entryA.path)
        )
        assertEquals(1, emptyWithSelection.selectionCount)
        assertFalse(emptyWithSelection.isAllSelected)

        val partialSelection = FilesUiState(
            currentEntries = listOf(entryA, entryB),
            selectedPaths = setOf(entryA.path)
        )
        assertEquals(1, partialSelection.selectionCount)
        assertFalse(partialSelection.isAllSelected)

        val fullSelection = partialSelection.copy(selectedPaths = setOf(entryA.path, entryB.path))
        assertEquals(2, fullSelection.selectionCount)
        assertTrue(fullSelection.isAllSelected)

        val staleSelection = FilesUiState(
            currentEntries = listOf(entryA, entryB),
            selectedPaths = setOf(entryA.path, "/w/other.txt")
        )
        assertEquals(2, staleSelection.selectionCount)
        assertFalse(staleSelection.isAllSelected)
    }

    private fun assertScreenUsesKeyedLazyItems(
        relativePath: String,
        requireCollectionCall: Boolean
    ) {
        val file = resolveSourceFile(relativePath)
        val calls = findLazyDslCalls(file.readText(Charsets.UTF_8))

        assertTrue(
            "$relativePath must define at least one keyed lazy list entry",
            calls.isNotEmpty()
        )
        val unkeyed = calls.filterNot { it.hasExplicitKey }
        assertTrue(
            "$relativePath contains unkeyed lazy list calls: " +
                unkeyed.joinToString { "${it.name} (line ${it.lineNumber})" },
            unkeyed.isEmpty()
        )
        if (requireCollectionCall) {
            val hasKeyedCollection = calls.any {
                (it.name == "items" || it.name == "itemsIndexed" || it.name == "gridItems") &&
                    it.hasExplicitKey
            }
            assertTrue(
                "$relativePath must use keyed items(...), itemsIndexed(...), or gridItems(...) calls",
                hasKeyedCollection
            )
        }
    }

    private fun resolveSourceFile(relativeUnderPackage: String): File {
        val candidates = listOf(
            File("src/main/java/team/pharos/files/$relativeUnderPackage"),
            File("app-files/src/main/java/team/pharos/files/$relativeUnderPackage")
        )
        return candidates.firstOrNull(File::exists)
            ?: error("None of the expected paths exist: ${candidates.joinToString()}")
    }

    private fun extractCallArgLists(sanitized: String, functionName: String): List<String> {
        val matcher = Regex("""(?<!\.)\b${Regex.escape(functionName)}\s*\(""")
        val argsList = mutableListOf<String>()
        for (match in matcher.findAll(sanitized)) {
            val openParen = match.range.last
            val closeParen = findMatchingCloseParen(sanitized, openParen)
            if (closeParen > openParen) {
                argsList.add(sanitized.substring(openParen + 1, closeParen))
            }
        }
        return argsList
    }

    private fun findLazyDslCalls(source: String): List<LazyDslCall> {
        val sanitized = stripCommentsAndStrings(source)
        val matcher = Regex("""(?<!\.)\b(item|items|itemsIndexed|gridItems|stickyHeader)\s*\(""")
        val calls = mutableListOf<LazyDslCall>()
        for (match in matcher.findAll(sanitized)) {
            val name = match.groupValues[1]
            val openParen = match.range.last
            val closeParen = findMatchingCloseParen(sanitized, openParen)
            val args = if (closeParen > openParen) {
                sanitized.substring(openParen + 1, closeParen)
            } else {
                ""
            }
            val lineNumber = sanitized.substring(0, match.range.first).count { it == '\n' } + 1
            calls.add(
                LazyDslCall(
                    name = name,
                    lineNumber = lineNumber,
                    hasExplicitKey = hasTopLevelKeyArgument(args)
                )
            )
        }
        return calls
    }

    private fun findMatchingCloseParen(text: String, openIndex: Int): Int {
        var depth = 0
        for (i in openIndex until text.length) {
            when (text[i]) {
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }

    private fun hasTopLevelKeyArgument(args: String): Boolean {
        var parenDepth = 0
        var braceDepth = 0
        var bracketDepth = 0
        var i = 0
        while (i < args.length) {
            val ch = args[i]
            when (ch) {
                '(' -> parenDepth++
                ')' -> if (parenDepth > 0) parenDepth--
                '{' -> braceDepth++
                '}' -> if (braceDepth > 0) braceDepth--
                '[' -> bracketDepth++
                ']' -> if (bracketDepth > 0) bracketDepth--
                else -> if (parenDepth == 0 && braceDepth == 0 && bracketDepth == 0 && ch == 'k') {
                    val prevOk = i == 0 || !isIdentPart(args[i - 1])
                    if (prevOk && args.startsWith("key", i)) {
                        val afterKey = i + 3
                        val nextOk = afterKey >= args.length || !isIdentPart(args[afterKey])
                        if (nextOk) {
                            var j = afterKey
                            while (j < args.length && args[j].isWhitespace()) j++
                            if (j < args.length && args[j] == '=' &&
                                (j + 1 >= args.length || args[j + 1] != '=')
                            ) {
                                return true
                            }
                        }
                    }
                }
            }
            i++
        }
        return false
    }

    private fun isIdentPart(ch: Char): Boolean = ch.isLetterOrDigit() || ch == '_'

    private fun stripCommentsAndStrings(source: String): String {
        val out = StringBuilder(source.length)
        var i = 0
        while (i < source.length) {
            val ch = source[i]
            val next = if (i + 1 < source.length) source[i + 1] else '\u0000'
            when {
                ch == '/' && next == '/' -> {
                    out.append("  ")
                    i += 2
                    while (i < source.length && source[i] != '\n') {
                        out.append(' ')
                        i++
                    }
                }

                ch == '/' && next == '*' -> {
                    out.append("  ")
                    i += 2
                    var depth = 1
                    while (i < source.length && depth > 0) {
                        val cur = source[i]
                        val peek = if (i + 1 < source.length) source[i + 1] else '\u0000'
                        if (cur == '/' && peek == '*') {
                            depth++
                            out.append("  ")
                            i += 2
                        } else if (cur == '*' && peek == '/') {
                            depth--
                            out.append("  ")
                            i += 2
                        } else {
                            out.append(if (cur == '\n') '\n' else ' ')
                            i++
                        }
                    }
                }

                source.startsWith("\"\"\"", i) -> {
                    out.append("   ")
                    i += 3
                    while (i < source.length && !source.startsWith("\"\"\"", i)) {
                        out.append(if (source[i] == '\n') '\n' else ' ')
                        i++
                    }
                    if (i < source.length) {
                        out.append("   ")
                        i += 3
                    }
                }

                ch == '"' -> {
                    out.append(' ')
                    i++
                    while (i < source.length && source[i] != '"') {
                        if (source[i] == '\\' && i + 1 < source.length) {
                            out.append("  ")
                            i += 2
                        } else {
                            out.append(if (source[i] == '\n') '\n' else ' ')
                            i++
                        }
                    }
                    if (i < source.length) {
                        out.append(' ')
                        i++
                    }
                }

                ch == '\'' -> {
                    out.append(' ')
                    i++
                    while (i < source.length && source[i] != '\'') {
                        if (source[i] == '\\' && i + 1 < source.length) {
                            out.append("  ")
                            i += 2
                        } else {
                            out.append(' ')
                            i++
                        }
                    }
                    if (i < source.length) {
                        out.append(' ')
                        i++
                    }
                }

                else -> {
                    out.append(ch)
                    i++
                }
            }
        }
        return out.toString()
    }

    private data class LazyDslCall(
        val name: String,
        val lineNumber: Int,
        val hasExplicitKey: Boolean
    )
}
