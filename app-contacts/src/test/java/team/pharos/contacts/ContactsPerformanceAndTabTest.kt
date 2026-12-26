package team.pharos.contacts

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.common.ContactRecord
import team.pharos.contacts.ui.ContactFilter
import team.pharos.contacts.ui.ContactSection
import team.pharos.contacts.ui.ContactsHighlightRange
import team.pharos.contacts.ui.ContactsPermissionStatus
import team.pharos.contacts.ui.ContactsUiState
import team.pharos.contacts.ui.FilteredContactItem
import team.pharos.contacts.ui.PharosContactsTab

class ContactsPerformanceAndTabTest {

    @Test
    fun pharosContactsNav_usesPharosTabContainer() {
        val navFile = resolveSourceFile("ui/PharosContactsNav.kt")
        val sanitized = stripCommentsAndStrings(navFile.readText(Charsets.UTF_8))

        assertTrue(
            "PharosContactsNav.kt must call PharosTabContainer for animated tab transitions and state retention",
            Regex("""\bPharosTabContainer\s*\(""").containsMatchIn(sanitized)
        )
    }

    @Test
    fun contactsListScreen_usesKeyedLazyItems() {
        assertScreenUsesKeyedLazyItems(
            relativePath = "ui/ContactsListScreen.kt",
            requireCollectionCall = true
        )
    }

    @Test
    fun hygieneScreen_usesKeyedLazyItems() {
        assertScreenUsesKeyedLazyItems(
            relativePath = "ui/HygieneScreen.kt",
            requireCollectionCall = false
        )
    }

    @Test
    fun birthdaysScreen_usesKeyedLazyItems() {
        assertScreenUsesKeyedLazyItems(
            relativePath = "ui/BirthdaysScreen.kt",
            requireCollectionCall = false
        )
    }

    @Test
    fun transferHubScreen_usesKeyedLazyItems() {
        assertScreenUsesKeyedLazyItems(
            relativePath = "ui/TransferHubScreen.kt",
            requireCollectionCall = false
        )
    }

    @Test
    fun contactsUiState_defaultsMatchExpectedInitialState() {
        val state = ContactsUiState()

        assertEquals(PharosContactsTab.CONTACTS, state.activeTab)
        assertEquals(ContactsPermissionStatus.NOT_REQUESTED, state.permissionStatus)
        assertTrue(state.canWriteContacts)
        assertFalse(state.isLoading)
        assertNull(state.errorMessage)
        assertTrue(state.allContacts.isEmpty())
        assertTrue(state.groups.isEmpty())
        assertTrue(state.accounts.isEmpty())
        assertEquals("", state.searchQuery)
        assertEquals(ContactFilter.ALL, state.activeFilter)
        assertNull(state.selectedGroupTitle)
        assertNull(state.selectedAccountKey)
        assertTrue(state.sections.isEmpty())
        assertTrue(state.sectionLetters.isEmpty())
        assertEquals(0, state.visibleCount)
        assertEquals(0, state.favoritesCount)
        assertEquals(0, state.needsAttentionCount)
        assertEquals(0, state.hygieneAttentionCount)
        assertEquals(0, state.duplicateClusterCount)
        assertEquals(0, state.birthdayCount)
        assertTrue(state.selectedIds.isEmpty())
        assertFalse(state.isMultiSelectActive)
        assertNull(state.pendingSnackbarMessage)
        assertFalse(state.snackbarIsUndoable)
        assertFalse(state.canUndo)
        assertFalse(state.sortByLastName)
        assertFalse(state.isReadOnly)
    }

    @Test
    fun contactsUiState_immutableTabSwitchingPreservesOriginalAndState() {
        assertEquals(
            listOf(
                PharosContactsTab.CONTACTS,
                PharosContactsTab.HYGIENE,
                PharosContactsTab.BIRTHDAYS,
                PharosContactsTab.SETTINGS
            ),
            PharosContactsTab.entries
        )

        val contact = ContactRecord(
            id = 42L,
            displayName = "Anna Orlova",
            phones = listOf("+79991234567")
        )
        val item = FilteredContactItem(
            contact = contact,
            primaryPhone = "+79991234567",
            sectionKey = "A",
            nameMatches = listOf(ContactsHighlightRange(0, 4))
        )
        val section = ContactSection(key = "A", items = listOf(item))

        val initial = ContactsUiState(
            activeTab = PharosContactsTab.CONTACTS,
            permissionStatus = ContactsPermissionStatus.GRANTED,
            allContacts = listOf(contact),
            searchQuery = "Anna",
            activeFilter = ContactFilter.FAVORITES,
            sections = listOf(section),
            sectionLetters = listOf("A"),
            visibleCount = 1,
            favoritesCount = 1,
            selectedIds = setOf(42L),
            isMultiSelectActive = true,
            sortByLastName = true
        )

        val switchedStates = PharosContactsTab.entries.map { tab ->
            initial.copy(activeTab = tab)
        }

        assertEquals(PharosContactsTab.CONTACTS, initial.activeTab)
        for ((index, tab) in PharosContactsTab.entries.withIndex()) {
            val next = switchedStates[index]
            assertEquals(tab, next.activeTab)
            assertEquals("Anna", next.searchQuery)
            assertEquals(ContactFilter.FAVORITES, next.activeFilter)
            assertEquals(listOf(section), next.sections)
            assertEquals(listOf("A"), next.sectionLetters)
            assertEquals(setOf(42L), next.selectedIds)
            assertTrue(next.isMultiSelectActive)
            assertTrue(next.sortByLastName)
            assertEquals(initial.copy(activeTab = tab), next)
        }
    }

    @Test
    fun contactsUiState_isReadOnlyReflectsPermissionAndWriteFlag() {
        assertFalse(
            ContactsUiState(
                permissionStatus = ContactsPermissionStatus.NOT_REQUESTED,
                canWriteContacts = false
            ).isReadOnly
        )
        assertFalse(
            ContactsUiState(
                permissionStatus = ContactsPermissionStatus.DENIED_CAN_RETRY,
                canWriteContacts = false
            ).isReadOnly
        )
        assertFalse(
            ContactsUiState(
                permissionStatus = ContactsPermissionStatus.PERMANENTLY_DENIED,
                canWriteContacts = false
            ).isReadOnly
        )
        assertFalse(
            ContactsUiState(
                permissionStatus = ContactsPermissionStatus.GRANTED,
                canWriteContacts = true
            ).isReadOnly
        )
        assertTrue(
            ContactsUiState(
                permissionStatus = ContactsPermissionStatus.GRANTED,
                canWriteContacts = false
            ).isReadOnly
        )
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
                (it.name == "items" || it.name == "itemsIndexed") && it.hasExplicitKey
            }
            assertTrue(
                "$relativePath must use keyed items(...) or itemsIndexed(...) calls",
                hasKeyedCollection
            )
        }
    }

    private fun resolveSourceFile(relativeUnderPackage: String): File {
        val candidates = listOf(
            File("src/main/java/team/pharos/contacts/$relativeUnderPackage"),
            File("app-contacts/src/main/java/team/pharos/contacts/$relativeUnderPackage")
        )
        return candidates.firstOrNull(File::exists)
            ?: error("None of the expected paths exist: ${candidates.joinToString()}")
    }

    private fun findLazyDslCalls(source: String): List<LazyDslCall> {
        val sanitized = stripCommentsAndStrings(source)
        val matcher = Regex("""(?<!\.)\b(item|items|itemsIndexed|stickyHeader)\s*\(""")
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
