package team.pharos.notes

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.crypto.DecryptionAuthException
import team.pharos.notes.core.AttachmentKind
import team.pharos.notes.core.DEFAULT_NOTEBOOK_COLOR_ARGB
import team.pharos.notes.core.NoteAttachment
import team.pharos.notes.core.NoteBacklink
import team.pharos.notes.core.NoteFilterMode
import team.pharos.notes.core.NoteGraph
import team.pharos.notes.core.NoteGraphEdge
import team.pharos.notes.core.NoteGraphNode
import team.pharos.notes.core.NoteItem
import team.pharos.notes.core.NoteRevision
import team.pharos.notes.core.NoteSortOrder
import team.pharos.notes.core.Notebook
import team.pharos.notes.core.WikilinkParser
import team.pharos.notes.crypto.LockedNoteCrypto
import team.pharos.notes.media.NoteAttachmentHelper

class NotesCoreAndWikilinkTest {
    private val phar02Magic = byteArrayOf(
        'P'.code.toByte(),
        'H'.code.toByte(),
        'A'.code.toByte(),
        'R'.code.toByte(),
        '0'.code.toByte(),
        '2'.code.toByte(),
    )

    private fun note(
        id: Long,
        title: String,
        content: String = "",
        isTrashed: Boolean = false,
        isLocked: Boolean = false,
        isPinned: Boolean = false,
        isArchived: Boolean = false,
    ): NoteItem = NoteItem(
        id = id,
        uid = "note-$id",
        notebookId = 1L,
        title = title,
        contentMarkdown = content,
        isPinned = isPinned,
        isArchived = isArchived,
        isTrashed = isTrashed,
        isLocked = isLocked,
    )

    // --- NoteModels contracts ---

    @Test
    fun noteModelEnumsExposeExpectedValues() {
        assertEquals(
            listOf(AttachmentKind.IMAGE, AttachmentKind.SKETCH, AttachmentKind.VOICE),
            AttachmentKind.entries,
        )
        assertEquals(
            listOf(
                NoteSortOrder.UPDATED_DESC,
                NoteSortOrder.CREATED_DESC,
                NoteSortOrder.TITLE_ASC,
                NoteSortOrder.MANUAL,
            ),
            NoteSortOrder.entries,
        )
        assertEquals(
            listOf(
                NoteFilterMode.ALL,
                NoteFilterMode.PINNED,
                NoteFilterMode.ARCHIVED,
                NoteFilterMode.TRASH,
                NoteFilterMode.LOCKED,
            ),
            NoteFilterMode.entries,
        )
        assertEquals(0xFF9C580C.toInt(), DEFAULT_NOTEBOOK_COLOR_ARGB)
    }

    @Test
    fun noteModelDefaultsAndGraphStructuresPreserveValues() {
        val item = NoteItem(
            uid = "uid-1",
            notebookId = 7L,
            title = "Roadmap",
            contentMarkdown = "See [[Overview]]",
        )
        assertEquals(0L, item.id)
        assertTrue(item.tags.isEmpty())
        assertFalse(item.isPinned)
        assertFalse(item.isArchived)
        assertFalse(item.isTrashed)
        assertFalse(item.isLocked)
        assertFalse(item.hasEncryptedPayload)
        assertNull(item.trashedAtMillis)

        val backlink = NoteBacklink(
            sourceNoteId = 2L,
            sourceTitle = "Index",
            targetTitle = "Roadmap",
        )
        assertEquals("", backlink.excerpt)

        val node = NoteGraphNode(noteId = 1L, title = "Roadmap", linkCount = 2)
        val edge = NoteGraphEdge(fromNoteId = 2L, toNoteId = 1L)
        val graph = NoteGraph(nodes = listOf(node), edges = listOf(edge))
        assertEquals(listOf(node), graph.nodes)
        assertEquals(listOf(edge), graph.edges)
    }

    // --- WikilinkParser.extractWikilinks ---

    @Test
    fun extractWikilinksParsesSimpleAliasedCyrillicAndMultiplePerLine() {
        val markdown = "Open [[Note]] and [[Note|Display]], also [[Проект А]] and [[Проект А | Основной план]] plus [[Trim Target |   ]]."
        val links = WikilinkParser.extractWikilinks(markdown)

        assertEquals(5, links.size)
        assertEquals("Note", links[0].targetTitle)
        assertNull(links[0].alias)
        assertEquals("[[Note]]", markdown.substring(links[0].startIndex, links[0].endIndex))

        assertEquals("Note", links[1].targetTitle)
        assertEquals("Display", links[1].alias)
        assertEquals("[[Note|Display]]", markdown.substring(links[1].startIndex, links[1].endIndex))

        assertEquals("Проект А", links[2].targetTitle)
        assertNull(links[2].alias)

        assertEquals("Проект А", links[3].targetTitle)
        assertEquals("Основной план", links[3].alias)

        assertEquals("Trim Target", links[4].targetTitle)
        assertNull(links[4].alias)
    }

    @Test
    fun extractWikilinksIgnoresFencedCodeBlocksAndInlineBackticks() {
        val markdown = """
            Visible [[Alpha]] link.
            Inline `[[HiddenInline]]` and double ``[[HiddenDouble]]`` ignored.
            ```markdown
            [[HiddenBacktickFence]]
            ```
            ~~~text
            [[HiddenTildeFence]]
            ~~~
            Closing [[Beta|Second]] link.
        """.trimIndent()

        val links = WikilinkParser.extractWikilinks(markdown)
        assertEquals(listOf("Alpha", "Beta"), links.map { it.targetTitle })
        assertEquals(listOf(null, "Second"), links.map { it.alias })
    }

    @Test
    fun extractWikilinksIgnoresBlankAndEmptyTargetLinks() {
        assertTrue(WikilinkParser.extractWikilinks("").isEmpty())
        val markdown = "[[]] [[   ]] [[|OnlyAlias]] [[Real]]"
        val links = WikilinkParser.extractWikilinks(markdown)
        assertEquals(listOf("Real"), links.map { it.targetTitle })
    }

    @Test
    fun extractWikilinksDoesNotSpanAcrossNewlines() {
        val markdown = "Broken [[First\nSecond]] and [[Valid]]."
        val links = WikilinkParser.extractWikilinks(markdown)
        assertEquals(listOf("Valid"), links.map { it.targetTitle })
    }

    // --- WikilinkParser.extractTags ---

    @Test
    fun extractTagsParsesLatinCyrillicNestedAndValidPrefixes() {
        val markdown = "#project #идея #work/q2 #plan/q3/ #dash- (#grouped) [#bracket] {#brace}, #comma; #semi: #colon"
        val tags = WikilinkParser.extractTags(markdown)

        assertEquals(
            listOf("project", "идея", "work/q2", "plan/q3", "dash", "grouped", "bracket", "brace", "comma", "semi", "colon"),
            tags,
        )
    }

    @Test
    fun extractTagsIgnoresHeadingsHexColorsAndUrlAnchors() {
        val markdown = """
            # Heading One
            ## Subheading Two
            Colors #AABBCC #fff #abcd #123456 #12345678
            Links https://example.com/#sec and www.example.com/#top
            Glued foo#notATag
            Keep #design
        """.trimIndent()

        assertEquals(listOf("design"), WikilinkParser.extractTags(markdown))
    }

    @Test
    fun extractTagsIgnoresCodeBlocksAndInlineSpans() {
        val markdown = """
            Inline `#codeTag` ignored.
            ```
            #fencedBacktick
            ```
            ~~~
            #fencedTilde
            ~~~
            Real #notes tag.
        """.trimIndent()

        assertEquals(listOf("notes"), WikilinkParser.extractTags(markdown))
    }

    @Test
    fun extractTagsDeduplicatesCaseInsensitivelyPreservingOrder() {
        assertTrue(WikilinkParser.extractTags("").isEmpty())
        val markdown = "#Project #идея #project #PROJECT #Идея #archive"
        assertEquals(listOf("project", "идея", "archive"), WikilinkParser.extractTags(markdown))
    }

    // --- WikilinkParser.extractMentions ---

    @Test
    fun extractMentionsParsesLatinCyrillicAndDeduplicatesCaseInsensitively() {
        val markdown = "Ping @Alex, @alex, @Иван, @иван, @ops_1 and @team-lead- today."
        assertEquals(listOf("Alex", "Иван", "ops_1", "team-lead"), WikilinkParser.extractMentions(markdown))
    }

    @Test
    fun extractMentionsIgnoresEmailsUrlsAndCodeRegions() {
        val markdown = """
            Mail user@example.com or first.last+tag@domain.org.
            Visit https://example.com/@profile for details.
            Inline `@ignoredInline` ignored.
            ```
            @ignoredFence
            ```
            Mention @Elena here.
        """.trimIndent()

        assertEquals(listOf("Elena"), WikilinkParser.extractMentions(markdown))
    }

    @Test
    fun extractMentionsReturnsEmptyForEmptyOrInvalidInput() {
        assertTrue(WikilinkParser.extractMentions("").isEmpty())
        assertTrue(WikilinkParser.extractMentions("@ @123").isEmpty())
    }

    // --- WikilinkParser.countChecklist ---

    @Test
    fun countChecklistCountsUncheckedCheckedNestedAndAlternateBullets() {
        val markdown = """
            - [ ] Draft outline
            - [x] Collect references
              - [ ] Add diagrams
              * [X] Review spelling
            + [x] Share link
            Regular bullet
        """.trimIndent()

        val stats = WikilinkParser.countChecklist(markdown)
        assertEquals(3, stats.checked)
        assertEquals(5, stats.total)
        assertFalse(stats.isComplete)
    }

    @Test
    fun countChecklistReportsCompleteOnlyWhenAllTasksCheckedAndNonEmpty() {
        val emptyStats = WikilinkParser.countChecklist("")
        assertEquals(0, emptyStats.checked)
        assertEquals(0, emptyStats.total)
        assertFalse(emptyStats.isComplete)

        val completeStats = WikilinkParser.countChecklist("- [x] First\n* [X] Second")
        assertEquals(2, completeStats.checked)
        assertEquals(2, completeStats.total)
        assertTrue(completeStats.isComplete)
    }

    @Test
    fun countChecklistIgnoresFencedCodeBlocks() {
        val markdown = """
            - [x] Check `config.yml` flag
            ```markdown
            - [ ] Ignored backtick task
            - [x] Ignored backtick done
            ```
            ~~~
            * [ ] Ignored tilde task
            ~~~
            - [ ] Real pending task
        """.trimIndent()

        val stats = WikilinkParser.countChecklist(markdown)
        assertEquals(1, stats.checked)
        assertEquals(2, stats.total)
        assertFalse(stats.isComplete)
    }

    // --- WikilinkParser.countWords & estimateReadingMinutes ---

    @Test
    fun countWordsHandlesEmptyCyrillicLatinUrlsAndFenceSyntax() {
        assertEquals(0, WikilinkParser.countWords(""))
        assertEquals(0, WikilinkParser.countWords("   \n\t  "))

        val markdown = """
            Привет мир hello world
            It's well-known
            [Docs](https://example.com/guide/start)
            https://example.org/ignored
            ```kotlin
            val count = 1
            ```
            ~~~
        """.trimIndent()

        // Привет, мир, hello, world, It's, well-known, Docs, val, count, 1
        assertEquals(10, WikilinkParser.countWords(markdown))
    }

    @Test
    fun estimateReadingMinutesReturnsZeroForEmptyAndOneForShortText() {
        assertEquals(0, WikilinkParser.estimateReadingMinutes(""))
        assertEquals(0, WikilinkParser.estimateReadingMinutes("   "))
        assertEquals(1, WikilinkParser.estimateReadingMinutes("One word"))
        val twoHundredWords = List(200) { "word" }.joinToString(" ")
        assertEquals(1, WikilinkParser.estimateReadingMinutes(twoHundredWords))
    }

    @Test
    fun estimateReadingMinutesScalesAboveTwoHundredWords() {
        val twoHundredOneWords = List(201) { "слово" }.joinToString(" ")
        assertEquals(2, WikilinkParser.estimateReadingMinutes(twoHundredOneWords))

        val fourHundredFiftyWords = List(450) { "text" }.joinToString(" ")
        assertEquals(3, WikilinkParser.estimateReadingMinutes(fourHundredFiftyWords))
    }

    // --- Backlinks, outgoing links, and local graph ---

    @Test
    fun buildBacklinksMatchesCaseInsensitivelySkipsSelfTrashedAndLocked() {
        val target = note(1L, "Project Alpha", "Self link [[Project Alpha]]")
        val sourceValid = note(2L, "Meeting Notes", "Discussed [[project alpha|Alpha]] milestones")
        val sourceTrashed = note(3L, "Old Draft", "Mentions [[Project Alpha]]", isTrashed = true)
        val sourceLocked = note(4L, "Private Entry", "Mentions [[Project Alpha]]", isLocked = true)
        val unrelated = note(5L, "Groceries", "Buy milk")
        val notes = listOf(target, sourceValid, sourceTrashed, sourceLocked, unrelated)

        val backlinks = WikilinkParser.buildBacklinks(notes, target)
        assertEquals(1, backlinks.size)
        assertEquals(2L, backlinks[0].sourceNoteId)
        assertEquals("Meeting Notes", backlinks[0].sourceTitle)
        assertEquals("Project Alpha", backlinks[0].targetTitle)
        assertTrue(backlinks[0].excerpt.isNotBlank())
        assertTrue(backlinks[0].excerpt.contains("project alpha"))

        val blankTitleTarget = note(6L, "   ", "")
        assertTrue(WikilinkParser.buildBacklinks(notes, blankTitleTarget).isEmpty())
    }

    @Test
    fun buildBacklinksTruncatesLongLineExcerptWithEllipsis() {
        val target = note(1L, "Architecture")
        val padding = "word ".repeat(25)
        val source = note(2L, "Journal", "$padding[[Architecture]] $padding")

        val backlinks = WikilinkParser.buildBacklinks(listOf(target, source), target)
        assertEquals(1, backlinks.size)
        val excerpt = backlinks[0].excerpt
        assertTrue(excerpt.isNotBlank())
        assertTrue(excerpt.contains("Architecture"))
        assertTrue(excerpt.startsWith("…") || excerpt.endsWith("…"))
    }

    @Test
    fun buildOutgoingLinksDeduplicatesAndIgnoresMissingSelfAndTrashed() {
        val source = note(
            1L,
            "Index",
            "Links [[Beta]], [[beta|Alias]], [[Missing]], [[Index]], [[Gamma]], [[TrashedNote]].",
        )
        val beta = note(2L, "Beta")
        val gamma = note(3L, "Gamma")
        val trashed = note(4L, "TrashedNote", isTrashed = true)

        val outgoing = WikilinkParser.buildOutgoingLinks(listOf(source, beta, gamma, trashed), source)
        assertEquals(listOf(2L, 3L), outgoing.map { it.id })
    }

    @Test
    fun buildLocalGraphExcludesTrashedLockedAndSelfLoopsAndDeduplicatesEdges() {
        val alpha = note(1L, "Alpha", "[[Beta]] [[beta|again]] [[Alpha]] [[Trashed]] [[Locked]]")
        val beta = note(2L, "Beta", "[[Alpha]] [[Gamma]]")
        val gamma = note(3L, "Gamma", "No outgoing links")
        val isolated = note(4L, "Isolated", "Standalone note")
        val trashed = note(5L, "Trashed", "[[Alpha]]", isTrashed = true)
        val locked = note(6L, "Locked", "[[Alpha]]", isLocked = true)

        val graph = WikilinkParser.buildLocalGraph(listOf(alpha, beta, gamma, isolated, trashed, locked))
        assertEquals(listOf(1L, 2L, 3L, 4L), graph.nodes.map { it.noteId })
        assertEquals(
            setOf(
                NoteGraphEdge(fromNoteId = 1L, toNoteId = 2L),
                NoteGraphEdge(fromNoteId = 2L, toNoteId = 1L),
                NoteGraphEdge(fromNoteId = 2L, toNoteId = 3L),
            ),
            graph.edges.toSet(),
        )
        assertEquals(3, graph.edges.size)

        val countsById = graph.nodes.associate { it.noteId to it.linkCount }
        assertEquals(2, countsById[1L]) // out: 2, in: 2
        assertEquals(3, countsById[2L]) // out: 1, 3; in: 1
        assertEquals(1, countsById[3L]) // out: -; in: 2
        assertEquals(0, countsById[4L]) // isolated
    }

    @Test
    fun buildLocalGraphReturnsEmptyGraphForEmptyOrOnlyExcludedNotes() {
        val emptyGraph = WikilinkParser.buildLocalGraph(emptyList())
        assertTrue(emptyGraph.nodes.isEmpty())
        assertTrue(emptyGraph.edges.isEmpty())

        val excludedOnly = listOf(
            note(1L, "Trashed", isTrashed = true),
            note(2L, "Locked", isLocked = true),
        )
        val graph = WikilinkParser.buildLocalGraph(excludedOnly)
        assertTrue(graph.nodes.isEmpty())
        assertTrue(graph.edges.isEmpty())
    }

    // --- LockedNoteCrypto ---

    @Test
    fun lockedNoteCryptoRoundTripsCyrillicMarkdownAndPreservesCallerPassphrase() {
        val plaintext = "# План недели\n\n- [x] Проверить резервную копию\n- [ ] Созвониться с командой\n\nDetail: **важно**"
        val passphrase = "amber-lantern".toCharArray()
        val expectedPassphrase = passphrase.copyOf()

        val encrypted = LockedNoteCrypto.encryptBody(plaintext, passphrase)
        assertTrue(encrypted.size > phar02Magic.size)
        assertArrayEquals(phar02Magic, encrypted.copyOfRange(0, phar02Magic.size))
        assertArrayEquals(expectedPassphrase, passphrase)

        val decrypted = LockedNoteCrypto.decryptBody(encrypted, passphrase)
        assertEquals(plaintext, decrypted)
        assertArrayEquals(expectedPassphrase, passphrase)

        LockedNoteCrypto.wipeChars(passphrase)
        assertTrue(passphrase.all { it == '\u0000' })
    }

    @Test
    fun lockedNoteCryptoRoundTripsEmptyBody() {
        val passphrase = "maple-cedar-42".toCharArray()
        val encrypted = LockedNoteCrypto.encryptBody("", passphrase)
        assertArrayEquals(phar02Magic, encrypted.copyOfRange(0, phar02Magic.size))
        assertEquals("", LockedNoteCrypto.decryptBody(encrypted, passphrase))
        LockedNoteCrypto.wipeChars(passphrase)
    }

    @Test
    fun lockedNoteCryptoRejectsWrongPassphrase() {
        val rightPassphrase = "amber-lantern".toCharArray()
        val wrongPassphrase = "silver-harbor".toCharArray()
        val wrongCopy = wrongPassphrase.copyOf()
        val encrypted = LockedNoteCrypto.encryptBody("Конфиденциальная запись", rightPassphrase)

        assertThrows(DecryptionAuthException::class.java) {
            LockedNoteCrypto.decryptBody(encrypted, wrongPassphrase)
        }
        assertArrayEquals(wrongCopy, wrongPassphrase)
        LockedNoteCrypto.wipeChars(rightPassphrase)
        LockedNoteCrypto.wipeChars(wrongPassphrase)
    }

    @Test
    fun lockedNoteCryptoRejectsTooShortPassphrase() {
        assertEquals(4, LockedNoteCrypto.MIN_PASSPHRASE_LENGTH)
        assertThrows(IllegalArgumentException::class.java) {
            LockedNoteCrypto.encryptBody("body", CharArray(0))
        }
        assertThrows(IllegalArgumentException::class.java) {
            LockedNoteCrypto.encryptBody("body", "abc".toCharArray())
        }
    }

    @Test
    fun lockedNoteCryptoRejectsEmptyPayload() {
        val passphrase = "amber-lantern".toCharArray()
        assertThrows(IllegalArgumentException::class.java) {
            LockedNoteCrypto.decryptBody(ByteArray(0), passphrase)
        }
        LockedNoteCrypto.wipeChars(passphrase)
    }

    @Test
    fun lockedNoteCryptoWipeCharsZeroesEntireArray() {
        val chars = "пароль-123".toCharArray()
        LockedNoteCrypto.wipeChars(chars)
        assertTrue(chars.all { it == '\u0000' })

        val empty = CharArray(0)
        LockedNoteCrypto.wipeChars(empty)
        assertEquals(0, empty.size)
    }

    // --- Additional edge cases: NoteModels, WikilinkParser, NoteAttachmentHelper ---

    @Test
    fun noteModelAuxiliaryDefaultsPreserveValues() {
        val notebook = Notebook(name = "Inbox")
        assertEquals(0L, notebook.id)
        assertEquals(DEFAULT_NOTEBOOK_COLOR_ARGB, notebook.colorArgb)
        assertFalse(notebook.isDefault)
        assertEquals(0L, notebook.createdAtMillis)

        val revision = NoteRevision(
            noteId = 3L,
            title = "Draft",
            contentMarkdown = "Body",
            createdAtMillis = 1234L,
        )
        assertEquals(0L, revision.id)
        assertEquals(3L, revision.noteId)
        assertEquals(1234L, revision.createdAtMillis)

        val attachment = NoteAttachment(
            noteId = 3L,
            kind = AttachmentKind.IMAGE,
            relativePath = "images/sample.jpg",
            mimeType = "image/jpeg",
            sizeBytes = 512L,
        )
        assertEquals(0L, attachment.id)
        assertNull(attachment.durationMillis)
        assertEquals(0L, attachment.createdAtMillis)
    }

    @Test
    fun extractWikilinksRespectsNestedFenceLengthIndentsUnclosedBackticksAndMultiPipes() {
        val markdown = buildString {
            append("````markdown\r\n")
            append("[[InsideFourBackticks]]\r\n")
            append("```\r\n")
            append("[[StillInsideFourBackticks]]\r\n")
            append("```` trailing text\r\n")
            append("[[StillUnclosed]]\r\n")
            append("````   \r\n")
            append("Unclosed `tick before [[VisibleAfterOrphan]]\r\n")
            append("    ```\r\n")
            append("[[FourSpaceIndentIsNotFence]]\r\n")
            append("[[Target|First|Second]]\r\n")
        }

        val links = WikilinkParser.extractWikilinks(markdown)
        assertEquals(
            listOf("VisibleAfterOrphan", "FourSpaceIndentIsNotFence", "Target"),
            links.map { it.targetTitle },
        )
        assertEquals(listOf(null, null, "First|Second"), links.map { it.alias })
    }

    @Test
    fun extractTagsRejectsDigitsUnderscoreInvalidPrefixAndNormalizesUppercaseNested() {
        val markdown = "# #123 #_under #-dash /#slash .#dot #Work/Q2///-- #UPPER"
        assertEquals(listOf("work/q2", "upper"), WikilinkParser.extractTags(markdown))
    }

    @Test
    fun extractMentionsRespectsValidPunctuationPrefixesAndRejectsGluedSymbols() {
        val markdown = "(@Alice) [@Bob], @Carol; :@Dave !@Eve foo_@bad1 foo-@bad2 foo+@bad3 foo%@bad4 @@bad5 @alice"
        assertEquals(listOf("Alice", "Bob", "Carol", "Dave", "Eve"), WikilinkParser.extractMentions(markdown))
    }

    @Test
    fun countChecklistHandlesTabsCrlfAndIgnoresEmptyCheckboxSyntax() {
        val markdown = "\t- [x] Tabbed done\r\n* [ ] Open\r\n- [ ]\r\n- [] Missing space\r\n"
        val stats = WikilinkParser.countChecklist(markdown)
        assertEquals(1, stats.checked)
        assertEquals(2, stats.total)
        assertFalse(stats.isComplete)
    }

    @Test
    fun countWordsAndReadingMinutesHandleCurlyApostrophesFtpWwwAndEmptyLinks() {
        val markdown = """
            Don’t visit ftp://files.example.org/pub or www.example.com/path
            [](https://example.com/empty)
               ```kotlin
            alpha beta
               ```
        """.trimIndent()
        assertEquals(5, WikilinkParser.countWords(markdown))

        val fourHundredWords = List(400) { "word" }.joinToString(" ")
        assertEquals(2, WikilinkParser.estimateReadingMinutes(fourHundredWords))
    }

    @Test
    fun buildBacklinksAndOutgoingLinksHandleDuplicatesLockedAndWhitespace() {
        val target = note(1L, "  Hub  ", "[[Shared]] [[Vault]] [[ ]]")
        val source = note(2L, "Log", "First [[Hub]] and second [[hub|H]]")
        val dup1 = note(3L, "Shared")
        val dup2 = note(4L, "shared")
        val locked = note(5L, "Vault", isLocked = true)
        val blank = note(6L, "  ")
        val notes = listOf(target, source, dup1, dup2, locked, blank)

        val backlinks = WikilinkParser.buildBacklinks(notes, target)
        assertEquals(1, backlinks.size)
        assertEquals(2L, backlinks[0].sourceNoteId)
        assertEquals("  Hub  ", backlinks[0].targetTitle)

        val outgoing = WikilinkParser.buildOutgoingLinks(notes, target)
        assertEquals(listOf(3L, 5L), outgoing.map { it.id })
    }

    @Test
    fun buildLocalGraphHandlesDuplicateTitlesAndUnresolvedLinks() {
        val a = note(1L, "A", "[[Dup]] [[Missing]] [[   ]]")
        val d1 = note(2L, "Dup", "No links")
        val d2 = note(3L, "dup", "[[A]]")

        val graph = WikilinkParser.buildLocalGraph(listOf(a, d1, d2))
        assertEquals(
            setOf(
                NoteGraphEdge(fromNoteId = 1L, toNoteId = 2L),
                NoteGraphEdge(fromNoteId = 3L, toNoteId = 1L),
            ),
            graph.edges.toSet(),
        )
        val countsById = graph.nodes.associate { it.noteId to it.linkCount }
        assertEquals(2, countsById[1L])
        assertEquals(1, countsById[2L])
        assertEquals(1, countsById[3L])
    }

    @Test
    fun noteAttachmentHelperConstantsMatchExpectedBounds() {
        assertEquals(16 * 1024 * 1024, NoteAttachmentHelper.MAX_IMAGE_BYTES)
        assertEquals(2048, NoteAttachmentHelper.MAX_DIMENSION_PX)
        assertEquals(10L * 60L * 1000L, NoteAttachmentHelper.DEFAULT_ORPHAN_GRACE_PERIOD_MS)
        assertEquals(24L * 60L * 60L * 1000L, NoteAttachmentHelper.DEFAULT_SHARED_CACHE_MAX_AGE_MS)
    }

    @Test
    fun cleanupOrphanFilesInRootRemovesOnlyStaleUnreferencedFiles() {
        val rootDir = Files.createTempDirectory("pharos-notes-orphan-test-").toFile()
        try {
            val now = 1_000_000_000L
            val grace = 60_000L

            fun createWithMtime(relPath: String, mtime: Long): File {
                val file = File(rootDir, relPath)
                file.parentFile?.mkdirs()
                file.writeBytes(byteArrayOf(1, 2, 3))
                assertTrue("Failed to set mtime for $relPath", file.setLastModified(mtime))
                return file
            }

            val staleOrphan = createWithMtime("images/stale-orphan.jpg", now - 120_000L)
            val boundaryOrphan = createWithMtime("sketches/boundary-orphan.png", now - grace)
            val freshOrphan = createWithMtime("sketches/fresh-orphan.png", now - 10_000L)
            val futureOrphan = createWithMtime("images/future-orphan.jpg", now + 30_000L)
            val refRel = createWithMtime("images/ref-rel.jpg", now - 120_000L)
            val refPrefixed = createWithMtime("images/ref-prefixed.jpg", now - 120_000L)
            val refBackslash = createWithMtime("sketches/ref-backslash.png", now - 120_000L)
            val refBare = createWithMtime("voice-ref.m4a", now - 120_000L)

            val deleted = NoteAttachmentHelper.cleanupOrphanFilesInRoot(
                rootDir = rootDir,
                referencedPaths = setOf(
                    "images/ref-rel.jpg",
                    "attachments/images/ref-prefixed.jpg",
                    "sketches\\ref-backslash.png",
                    "voice-ref.m4a",
                ),
                gracePeriodMs = grace,
                nowMillis = now,
            )

            assertEquals(2, deleted)
            assertFalse(staleOrphan.exists())
            assertFalse(boundaryOrphan.exists())
            assertTrue(freshOrphan.exists())
            assertTrue(futureOrphan.exists())
            assertTrue(refRel.exists())
            assertTrue(refPrefixed.exists())
            assertTrue(refBackslash.exists())
            assertTrue(refBare.exists())
        } finally {
            rootDir.deleteRecursively()
        }
    }

    @Test
    fun cleanupOrphanFilesInRootHandlesMissingDirAndRejectsNegativeGracePeriod() {
        val missingDir = File(System.getProperty("java.io.tmpdir"), "pharos-notes-missing-${System.nanoTime()}")
        assertEquals(0, NoteAttachmentHelper.cleanupOrphanFilesInRoot(missingDir, emptySet()))
        assertThrows(IllegalArgumentException::class.java) {
            NoteAttachmentHelper.cleanupOrphanFilesInRoot(missingDir, emptySet(), gracePeriodMs = -1L)
        }
    }
}
