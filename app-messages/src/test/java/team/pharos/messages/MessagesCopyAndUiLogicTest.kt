package team.pharos.messages

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import team.pharos.design.components.PharosGuideSection
import team.pharos.messages.core.SmsThreadSummary
import team.pharos.messages.core.mergeDuplicateThreads
import team.pharos.messages.data.SmsRepository
import team.pharos.messages.ui.HELP_TECHNICAL_DETAILS_SECTION_ID
import team.pharos.messages.ui.buildEnglishMessagesGuideSections
import team.pharos.messages.ui.buildRussianMessagesGuideSections
import team.pharos.messages.ui.findMatchingThread
import team.pharos.messages.ui.findMatchingThreadByIdOrAddress

class MessagesCopyAndUiLogicTest {

    @Test
    fun stringsXml_hasExactEnRuParityAndMatchingFormatSpecifiers() {
        val enFile = resolveModuleFile("src/main/res/values/strings.xml")
        val ruFile = resolveModuleFile("src/main/res/values-ru/strings.xml")

        val enParsed = parseStringResources(enFile)
        val ruParsed = parseStringResources(ruFile)

        assertTrue(
            "Duplicate string keys in values/strings.xml: ${enParsed.duplicates}",
            enParsed.duplicates.isEmpty()
        )
        assertTrue(
            "Duplicate string keys in values-ru/strings.xml: ${ruParsed.duplicates}",
            ruParsed.duplicates.isEmpty()
        )

        val missingInRu = enParsed.entries.keys - ruParsed.entries.keys
        val extraInRu = ruParsed.entries.keys - enParsed.entries.keys
        assertTrue(
            "EN/RU strings.xml key mismatch: missingInRu=$missingInRu, extraInRu=$extraInRu",
            missingInRu.isEmpty() && extraInRu.isEmpty()
        )

        val specMismatches = mutableListOf<String>()
        for ((key, enValue) in enParsed.entries) {
            val ruValue = ruParsed.entries[key] ?: continue
            val enSpecs = extractFormatSpecifiers(enValue)
            val ruSpecs = extractFormatSpecifiers(ruValue)
            if (enSpecs != ruSpecs) {
                specMismatches.add("$key: en=$enSpecs ru=$ruSpecs")
            }
        }
        assertTrue(
            "Format specifier mismatch between EN and RU strings.xml: $specMismatches",
            specMismatches.isEmpty()
        )
    }

    @Test
    fun stringsXml_primaryUserStringsContainNoForbiddenJargon() {
        val resourceFiles = listOf(
            "values/strings.xml" to resolveModuleFile("src/main/res/values/strings.xml"),
            "values-ru/strings.xml" to resolveModuleFile("src/main/res/values-ru/strings.xml")
        )

        val violations = mutableListOf<String>()
        for ((label, file) in resourceFiles) {
            val parsed = parseStringResources(file)
            for ((key, value) in parsed.entries) {
                if (isTechnicalOnlyStringKey(key)) continue
                for ((termLabel, regex) in FORBIDDEN_PRIMARY_JARGON) {
                    if (regex.containsMatchIn(value)) {
                        violations.add("$label [$key] contains '$termLabel': \"$value\"")
                    }
                }
            }
        }

        assertTrue(
            "Forbidden technical jargon found in primary user strings:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }

    @Test
    fun primaryUiScreens_containNoForbiddenPrimaryJargonLiterals() {
        val targetFiles = listOf(
            "src/main/java/team/pharos/messages/ui/BlockedMessagesScreen.kt",
            "src/main/java/team/pharos/messages/ui/MessagesSettingsScreen.kt",
            "src/main/java/team/pharos/messages/ui/ArcaAndGuestDialogs.kt",
            "src/main/java/team/pharos/messages/ui/ConversationsScreen.kt",
            "src/main/java/team/pharos/messages/ui/ConversationDetailScreen.kt",
            "src/main/java/team/pharos/messages/ui/NewMessageScreen.kt"
        )

        val violations = mutableListOf<String>()
        for (relPath in targetFiles) {
            val file = resolveModuleFile(relPath)
            val literals = extractKotlinStringLiterals(file.readText(Charsets.UTF_8))
            for ((lineNumber, literal) in literals) {
                for ((termLabel, regex) in FORBIDDEN_PRIMARY_JARGON) {
                    if (regex.containsMatchIn(literal)) {
                        violations.add("$relPath:$lineNumber contains '$termLabel' in \"$literal\"")
                    }
                }
            }
        }

        assertTrue(
            "Forbidden primary-UI jargon literals found:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }

    @Test
    fun blockedMessagesScreen_usesSentenceCaseMatchTypeLabels() {
        val blockedFile = resolveModuleFile("src/main/java/team/pharos/messages/ui/BlockedMessagesScreen.kt")
        val literals = extractKotlinStringLiterals(blockedFile.readText(Charsets.UTF_8))
        val forbiddenAllCapsLabels = setOf("EXACT", "PREFIX", "KEYWORD", "ТОЧНО", "ПРЕФИКС", "СЛОВО")

        val violations = literals
            .filter { (_, literal) -> literal.trim() in forbiddenAllCapsLabels }
            .map { (line, literal) -> "BlockedMessagesScreen.kt:$line uses ALL-CAPS label \"$literal\"" }

        assertTrue(
            "Found ALL-CAPS spam match-type labels in BlockedMessagesScreen.kt:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }

    @Test
    fun helpGuide_primarySectionsHaveZeroJargonAndTechnicalDetailsStartsCollapsed() {
        val enSections = buildEnglishMessagesGuideSections()
        val ruSections = buildRussianMessagesGuideSections()

        assertEquals(
            "EN and RU help guide section IDs must match in order",
            enSections.map { it.id },
            ruSections.map { it.id }
        )

        for ((localeLabel, sections) in listOf("EN" to enSections, "RU" to ruSections)) {
            val technicalSection = sections.lastOrNull()
            assertNotNull("$localeLabel help guide must not be empty", technicalSection)
            assertEquals(
                "$localeLabel technical details must be the final section",
                HELP_TECHNICAL_DETAILS_SECTION_ID,
                technicalSection!!.id
            )
            assertFalse(
                "$localeLabel technical details section must start collapsed",
                technicalSection.initiallyExpanded
            )

            val violations = mutableListOf<String>()
            sections
                .filter { it.id != HELP_TECHNICAL_DETAILS_SECTION_ID }
                .forEach { section ->
                    collectSectionTexts(section).forEach { (field, text) ->
                        for ((termLabel, regex) in FORBIDDEN_PRIMARY_JARGON) {
                            if (regex.containsMatchIn(text)) {
                                violations.add("$localeLabel [${section.id}/$field] contains '$termLabel'")
                            }
                        }
                    }
                }
            assertTrue(
                "Forbidden jargon in $localeLabel primary help sections:\n${violations.joinToString("\n")}",
                violations.isEmpty()
            )
        }
    }

    @Test
    fun mergedThreadLookup_matchesPrimarySecondaryIdsAndRuPhoneVariants() {
        val oldest = SmsThreadSummary(
            threadId = 10L,
            address = "9991234567",
            displayName = "Елена Соколова",
            snippet = "Первое сообщение",
            timestampMillis = 1_770_000_100_000L,
            unreadCount = 1,
            messageCount = 2
        )
        val secondary = SmsThreadSummary(
            threadId = 20L,
            address = "89991234567",
            displayName = null,
            snippet = "Второе сообщение",
            timestampMillis = 1_770_000_200_000L,
            unreadCount = 1,
            messageCount = 3
        )
        val primary = SmsThreadSummary(
            threadId = 30L,
            address = "+79991234567",
            displayName = null,
            snippet = "Новое сообщение",
            timestampMillis = 1_770_000_300_000L,
            unreadCount = 2,
            messageCount = 4
        )
        val unrelated = SmsThreadSummary(
            threadId = 99L,
            address = "+79990001122",
            displayName = "Сергей",
            snippet = "Другой чат",
            timestampMillis = 1_770_000_250_000L,
            unreadCount = 0,
            messageCount = 1
        )
        val groupThread = SmsThreadSummary(
            threadId = 120L,
            address = "+79991234567, +79990001122",
            displayName = "Группа",
            snippet = "Общий чат",
            timestampMillis = 1_770_000_400_000L,
            unreadCount = 0,
            messageCount = 1
        )

        val merged = mergeDuplicateThreads(
            listOf(oldest, secondary, primary, unrelated, groupThread),
            SmsRepository::canonicalAddressKey
        )
        assertEquals(3, merged.size)

        val targetMerged = merged.first { it.threadId == 30L }
        assertEquals(listOf(30L, 20L, 10L), targetMerged.allThreadIds)
        assertEquals("Елена Соколова", targetMerged.displayName)
        assertEquals(4, targetMerged.unreadCount)
        assertEquals(9, targetMerged.messageCount)

        assertEquals(targetMerged, findMatchingThread(merged, "30"))
        assertEquals(targetMerged, findMatchingThread(merged, "20"))
        assertEquals(targetMerged, findMatchingThread(merged, "10"))
        assertEquals(targetMerged, findMatchingThread(merged, "+79991234567"))
        assertEquals(targetMerged, findMatchingThread(merged, "89991234567"))
        assertEquals(targetMerged, findMatchingThread(merged, "8 (999) 123-45-67"))

        assertEquals(
            targetMerged,
            findMatchingThreadByIdOrAddress(merged, threadId = 20L, address = "")
        )
        assertEquals(
            targetMerged,
            findMatchingThreadByIdOrAddress(merged, threadId = null, address = "8-999-123-45-67")
        )
        assertEquals(
            targetMerged,
            findMatchingThreadByIdOrAddress(merged, threadId = 9999L, address = "89991234567")
        )

        val unrelatedMatch = findMatchingThread(merged, "99")
        assertNotNull(unrelatedMatch)
        assertEquals(99L, unrelatedMatch!!.threadId)

        val groupMatch = findMatchingThread(merged, "120")
        assertNotNull(groupMatch)
        assertEquals(120L, groupMatch!!.threadId)

        assertNull(findMatchingThread(merged, "777"))
        assertNull(findMatchingThread(merged, "+79998887766"))
        assertNull(findMatchingThread(merged, "   "))
    }

    private fun collectSectionTexts(section: PharosGuideSection): List<Pair<String, String>> = buildList {
        add("title" to section.title)
        section.summary?.let { add("summary" to it) }
        section.items.forEach { item ->
            add("${item.id}.title" to item.title)
            add("${item.id}.body" to item.body)
            item.callout?.let { callout ->
                callout.title?.let { add("${item.id}.callout.title" to it) }
                add("${item.id}.callout.body" to callout.body)
            }
            item.table?.let { table ->
                table.caption?.let { add("${item.id}.table.caption" to it) }
                table.headers.forEachIndexed { idx, header ->
                    add("${item.id}.table.header[$idx]" to header)
                }
                table.rows.forEachIndexed { rowIdx, row ->
                    row.forEachIndexed { colIdx, cell ->
                        add("${item.id}.table.cell[$rowIdx][$colIdx]" to cell)
                    }
                }
            }
        }
    }

    private fun isTechnicalOnlyStringKey(key: String): Boolean =
        key.contains("_technical_") ||
            key.endsWith("_technical") ||
            key.startsWith("help_technical_")

    private fun resolveModuleFile(relativePath: String): File {
        val direct = File(relativePath)
        if (direct.isFile) return direct
        val fromRoot = File("app-messages/$relativePath")
        if (fromRoot.isFile) return fromRoot
        error("Could not locate $relativePath from cwd=${File(".").absolutePath}")
    }

    private fun parseStringResources(xmlFile: File): ParsedStringResources {
        val document = parseXml(xmlFile)
        val nodes = document.getElementsByTagName("string")
        val entries = linkedMapOf<String, String>()
        val duplicates = mutableListOf<String>()
        for (i in 0 until nodes.length) {
            val element = nodes.item(i) as? Element ?: continue
            val name = element.getAttribute("name")
            if (name.isBlank()) continue
            if (entries.containsKey(name)) {
                duplicates.add(name)
            } else {
                entries[name] = element.textContent.orEmpty()
            }
        }
        return ParsedStringResources(entries = entries, duplicates = duplicates)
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

    private fun extractFormatSpecifiers(value: String): List<String> =
        FORMAT_SPECIFIER_REGEX
            .findAll(value.replace("%%", ""))
            .map { it.value }
            .sorted()
            .toList()

    private fun extractKotlinStringLiterals(source: String): List<Pair<Int, String>> {
        val result = mutableListOf<Pair<Int, String>>()
        var i = 0
        var line = 1
        while (i < source.length) {
            val ch = source[i]
            val next = if (i + 1 < source.length) source[i + 1] else '\u0000'
            when {
                ch == '\n' -> {
                    line++
                    i++
                }

                ch == '/' && next == '/' -> {
                    i += 2
                    while (i < source.length && source[i] != '\n') i++
                }

                ch == '/' && next == '*' -> {
                    i += 2
                    var depth = 1
                    while (i < source.length && depth > 0) {
                        val cur = source[i]
                        val peek = if (i + 1 < source.length) source[i + 1] else '\u0000'
                        when {
                            cur == '\n' -> {
                                line++
                                i++
                            }
                            cur == '/' && peek == '*' -> {
                                depth++
                                i += 2
                            }
                            cur == '*' && peek == '/' -> {
                                depth--
                                i += 2
                            }
                            else -> i++
                        }
                    }
                }

                source.startsWith("\"\"\"", i) -> {
                    val startLine = line
                    i += 3
                    val sb = StringBuilder()
                    while (i < source.length && !source.startsWith("\"\"\"", i)) {
                        if (source[i] == '\n') line++
                        sb.append(source[i])
                        i++
                    }
                    if (i < source.length) i += 3
                    result.add(startLine to sb.toString())
                }

                ch == '"' -> {
                    val startLine = line
                    i++
                    val sb = StringBuilder()
                    while (i < source.length && source[i] != '"') {
                        if (source[i] == '\\' && i + 1 < source.length) {
                            sb.append(source[i])
                            sb.append(source[i + 1])
                            if (source[i + 1] == '\n') line++
                            i += 2
                        } else {
                            if (source[i] == '\n') line++
                            sb.append(source[i])
                            i++
                        }
                    }
                    if (i < source.length) i++
                    result.add(startLine to sb.toString())
                }

                ch == '\'' -> {
                    i++
                    while (i < source.length && source[i] != '\'') {
                        if (source[i] == '\\' && i + 1 < source.length) {
                            i += 2
                        } else {
                            if (source[i] == '\n') line++
                            i++
                        }
                    }
                    if (i < source.length) i++
                }

                else -> i++
            }
        }
        return result
    }

    private data class ParsedStringResources(
        val entries: Map<String, String>,
        val duplicates: List<String>
    )

    private companion object {
        val FORMAT_SPECIFIER_REGEX = Regex("""%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[a-zA-Z]""")

        val FORBIDDEN_PRIMARY_JARGON = listOf(
            "VISIBILITY_PRIVATE" to Regex("""VISIBILITY_PRIVATE""", RegexOption.IGNORE_CASE),
            "isolatedProcess" to Regex("""isolatedProcess""", RegexOption.IGNORE_CASE),
            "EXACT, PREFIX" to Regex("""EXACT\s*,\s*PREFIX""", RegexOption.IGNORE_CASE),
            "org.arca.viewer" to Regex("""org\.arca\.viewer""", RegexOption.IGNORE_CASE),
            "E2EE" to Regex("""\bE2EE\b""", RegexOption.IGNORE_CASE)
        )
    }
}
