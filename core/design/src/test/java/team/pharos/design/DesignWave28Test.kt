package team.pharos.design

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.common.SupportLinks
import team.pharos.design.chrome.PharosNavLabelSpec
import team.pharos.design.chrome.formatPharosNavBadgeCount
import team.pharos.design.chrome.resolvePharosNavLabelSpec
import team.pharos.design.chrome.resolvePharosNavRailWidthDp
import team.pharos.design.components.PharosCalloutTone
import team.pharos.design.components.PharosGuideCallout
import team.pharos.design.components.PharosGuideCodeExample
import team.pharos.design.components.PharosGuideContentTypes
import team.pharos.design.components.PharosGuideItem
import team.pharos.design.components.PharosGuideSection
import team.pharos.design.components.PharosGuideTable
import team.pharos.design.components.buildInitialGuideExpandedState
import team.pharos.design.components.computeGuideTableColumnCount
import team.pharos.design.components.computeGuideTableColumnWidthDp
import team.pharos.design.components.defaultGuideLabels
import team.pharos.design.components.extractReleaseDate
import team.pharos.design.components.filterGuideSections
import team.pharos.design.components.guideSectionLazyItemIndex
import team.pharos.design.components.isRussianGuideLocale
import team.pharos.design.components.isSafeExternalHttpsUrl
import team.pharos.design.components.nextGuideSectionExpanded
import team.pharos.design.components.resolveGuideLocale
import team.pharos.design.components.resolveGuideSectionExpanded
import team.pharos.design.components.resolveUpdateCheckSubtitle
import team.pharos.design.components.shouldFitGuideTableToViewport
import team.pharos.design.components.shouldShowGuideJumpChips
import team.pharos.design.tokens.PharosMotion
import team.pharos.design.tokens.shouldReduceMotion

class DesignWave28Test {

    private val sampleSections = listOf(
        PharosGuideSection(
            id = "overview",
            title = "Overview",
            summary = "Offline vault and local sync basics",
            initiallyExpanded = true,
            items = listOf(
                PharosGuideItem(
                    id = "keys",
                    title = "Local keys",
                    body = "Keys never leave this device.",
                    keywords = listOf("vault", "ключ"),
                    codeExamples = listOf(
                        PharosGuideCodeExample(
                            label = "Backup filename",
                            code = "pharos_backup_2026.enc",
                            caption = "Encrypted local export"
                        )
                    )
                ),
                PharosGuideItem(
                    id = "notes",
                    title = "Privacy notes",
                    body = "No network traffic is sent.",
                    callout = PharosGuideCallout(
                        title = "Reminder",
                        body = "Keep recovery phrase offline.",
                        tone = PharosCalloutTone.CAUTION
                    )
                )
            )
        ),
        PharosGuideSection(
            id = "formats",
            title = "Formats",
            initiallyExpanded = false,
            items = listOf(
                PharosGuideItem(
                    id = "vcard",
                    title = "vCard support",
                    body = "Import and export contacts.",
                    table = PharosGuideTable(
                        headers = listOf("Format", "Version"),
                        rows = listOf(
                            listOf("vCard", "4.0"),
                            listOf("CSV", "RFC 4180")
                        ),
                        caption = "Standard offline formats"
                    )
                )
            )
        )
    )

    @Test
    fun helpGuideLocaleAndLabels_resolveRussianAndEnglish() {
        val ruLocale = Locale.forLanguageTag("ru-RU")
        val enLocale = Locale.ENGLISH

        assertTrue(isRussianGuideLocale(ruLocale))
        assertTrue(isRussianGuideLocale(Locale.forLanguageTag("ru")))
        assertFalse(isRussianGuideLocale(enLocale))

        assertEquals(ruLocale, resolveGuideLocale(configurationLocale = ruLocale, defaultLocale = enLocale))
        assertEquals(enLocale, resolveGuideLocale(configurationLocale = null, defaultLocale = enLocale))

        val ruLabels = defaultGuideLabels(ruLocale)
        val enLabels = defaultGuideLabels(enLocale)
        assertNotEquals(ruLabels, enLabels)
        assertTrue(ruLabels.searchPlaceholder.isNotBlank())
        assertTrue(ruLabels.clearSearch.isNotBlank())
        assertTrue(enLabels.searchPlaceholder.isNotBlank())
        assertTrue(enLabels.clearSearch.isNotBlank())
        assertEquals("Back", enLabels.back)
        assertEquals("Назад", ruLabels.back)
    }

    @Test
    fun helpGuideFilteringAndExpansionState_handleSearchAndToggles() {
        assertEquals(sampleSections, filterGuideSections(sampleSections, "   "))
        assertEquals(2, filterGuideSections(sampleSections, "LOCAL SYNC").single().items.size)
        assertEquals(listOf("keys"), filterGuideSections(sampleSections, "КЛЮЧ").single().items.map { it.id })
        assertEquals(listOf("vcard"), filterGuideSections(sampleSections, "rfc 4180").single().items.map { it.id })
        assertEquals(listOf("notes"), filterGuideSections(sampleSections, "recovery phrase").single().items.map { it.id })
        assertTrue(filterGuideSections(sampleSections, "missing-query-token").isEmpty())

        val initial = buildInitialGuideExpandedState(sampleSections)
        assertEquals(mapOf("overview" to true, "formats" to false), initial)

        val collapsedSection = sampleSections[1]
        assertFalse(resolveGuideSectionExpanded(collapsedSection, isSearching = false, expandedState = initial))
        assertTrue(resolveGuideSectionExpanded(collapsedSection, isSearching = true, expandedState = initial))
        assertFalse(resolveGuideSectionExpanded(collapsedSection, isSearching = false, expandedState = emptyMap()))

        assertFalse(nextGuideSectionExpanded(currentExpanded = true, initiallyExpanded = false))
        assertTrue(nextGuideSectionExpanded(currentExpanded = false, initiallyExpanded = true))
        assertFalse(nextGuideSectionExpanded(currentExpanded = null, initiallyExpanded = true))
        assertTrue(nextGuideSectionExpanded(currentExpanded = null, initiallyExpanded = false))
    }

    @Test
    fun helpGuideJumpChipsAndTableSizing_adaptToFontScale() {
        assertTrue(shouldShowGuideJumpChips(sampleSections, isSearching = false))
        assertFalse(shouldShowGuideJumpChips(sampleSections, isSearching = true))
        assertFalse(shouldShowGuideJumpChips(sampleSections.take(1), isSearching = false))

        assertEquals(2, guideSectionLazyItemIndex(sectionIndex = 0, showJumpChips = true))
        assertEquals(4, guideSectionLazyItemIndex(sectionIndex = 2, showJumpChips = true))
        assertEquals(1, guideSectionLazyItemIndex(sectionIndex = 0, showJumpChips = false))
        assertEquals(1, guideSectionLazyItemIndex(sectionIndex = -3, showJumpChips = false))

        assertEquals(5, setOf(
            PharosGuideContentTypes.SEARCH,
            PharosGuideContentTypes.JUMP_CHIPS,
            PharosGuideContentTypes.EMPTY,
            PharosGuideContentTypes.SECTION,
            PharosGuideContentTypes.JUMP_CHIP
        ).size)

        val raggedTable = PharosGuideTable(
            headers = listOf("Col 1", "Col 2"),
            rows = listOf(listOf("A", "B", "C"))
        )
        assertEquals(3, computeGuideTableColumnCount(raggedTable))
        assertEquals(148f, computeGuideTableColumnWidthDp(0.85f), 0.01f)
        assertEquals(148f * 1.3f, computeGuideTableColumnWidthDp(1.3f), 0.01f)
        assertEquals(148f * 1.6f, computeGuideTableColumnWidthDp(2.2f), 0.01f)
        assertEquals(148f, computeGuideTableColumnWidthDp(Float.NaN), 0.01f)

        assertTrue(shouldFitGuideTableToViewport(columnCount = 1, availableWidthDp = 180f, fontScale = 1.6f))
        assertTrue(shouldFitGuideTableToViewport(columnCount = 2, availableWidthDp = 240f, fontScale = 1.3f))
        assertFalse(shouldFitGuideTableToViewport(columnCount = 2, availableWidthDp = 220f, fontScale = 1.3f))
        assertTrue(shouldFitGuideTableToViewport(columnCount = 3, availableWidthDp = 300f, fontScale = 1.0f))
        assertFalse(shouldFitGuideTableToViewport(columnCount = 3, availableWidthDp = 320f, fontScale = 1.3f))
        assertFalse(shouldFitGuideTableToViewport(columnCount = 4, availableWidthDp = 600f, fontScale = 1.0f))
        assertFalse(shouldFitGuideTableToViewport(columnCount = 2, availableWidthDp = Float.NaN, fontScale = 1.0f))
    }

    @Test
    fun reducedMotionHelpers_collapseSpecsAndTransitionsCleanly() {
        assertTrue(shouldReduceMotion(0f))
        assertTrue(shouldReduceMotion(-1f))
        assertTrue(PharosMotion.shouldReduceMotion(-0.01f))
        assertFalse(shouldReduceMotion(0.5f))
        assertFalse(shouldReduceMotion(1f))
        assertFalse(shouldReduceMotion(Float.NaN))
        assertFalse(shouldReduceMotion(Float.POSITIVE_INFINITY))

        assertEquals(0, PharosMotion.effectiveDurationMs(140, reducedMotion = true))
        assertEquals(140, PharosMotion.effectiveDurationMs(140, reducedMotion = false))
        assertEquals(0, PharosMotion.effectiveDurationMs(-25, reducedMotion = false))

        assertTrue(PharosMotion.instantFloatSpec is SnapSpec)
        assertTrue(PharosMotion.instantDpSpec is SnapSpec)
        assertTrue(PharosMotion.instantColorSpec is SnapSpec)

        val customFloatSpec = tween<Float>(durationMillis = 120)
        val customDpSpec = tween<Dp>(durationMillis = 120)
        val customColorSpec = tween<Color>(durationMillis = 120)
        assertSame(PharosMotion.instantFloatSpec, PharosMotion.floatSpec(customFloatSpec, reducedMotion = true))
        assertSame(customFloatSpec, PharosMotion.floatSpec(customFloatSpec, reducedMotion = false))
        assertSame(PharosMotion.instantDpSpec, PharosMotion.dpSpec(customDpSpec, reducedMotion = true))
        assertSame(customDpSpec, PharosMotion.dpSpec(customDpSpec, reducedMotion = false))
        assertSame(PharosMotion.instantColorSpec, PharosMotion.colorSpec(customColorSpec, reducedMotion = true))
        assertSame(customColorSpec, PharosMotion.colorSpec(customColorSpec, reducedMotion = false))
        assertTrue(PharosMotion.animationSpec(customFloatSpec, reducedMotion = true) is SnapSpec)
        assertSame(customFloatSpec, PharosMotion.animationSpec(customFloatSpec, reducedMotion = false))

        assertEquals(EnterTransition.None, PharosMotion.tabEnterTransition(reducedMotion = true))
        assertEquals(ExitTransition.None, PharosMotion.tabExitTransition(reducedMotion = true))
        assertNotEquals(EnterTransition.None, PharosMotion.tabEnterTransition(reducedMotion = false))
        assertNotEquals(ExitTransition.None, PharosMotion.tabExitTransition(reducedMotion = false))

        val reducedTransform = PharosMotion.tabContentTransform(reducedMotion = true)
        assertEquals(EnterTransition.None, reducedTransform.targetContentEnter)
        assertEquals(ExitTransition.None, reducedTransform.initialContentExit)

        val standardTransform = PharosMotion.tabContentTransform(reducedMotion = false)
        assertNotEquals(EnterTransition.None, standardTransform.targetContentEnter)
        assertNotEquals(ExitTransition.None, standardTransform.initialContentExit)
    }

    @Test
    fun adaptiveNavAndUpdateHelpers_scaleForFiveTabsAndFormatMetadata() {
        val standardSpec = resolvePharosNavLabelSpec(itemCount = 4, fontScale = 1.0f)
        assertEquals(PharosNavLabelSpec(11f, 13f, -0.2f, 2, 56f), standardSpec)

        val fiveTabSpec = resolvePharosNavLabelSpec(itemCount = 5, fontScale = 1.0f)
        assertEquals(PharosNavLabelSpec(10.5f, 12.5f, -0.2f, 2, 52f), fiveTabSpec)

        val fiveTabLargeSpec = resolvePharosNavLabelSpec(itemCount = 5, fontScale = 1.3f)
        assertEquals(PharosNavLabelSpec(10f, 12f, -0.25f, 2, 52f), fiveTabLargeSpec)
        assertEquals(fiveTabSpec, resolvePharosNavLabelSpec(itemCount = 5, fontScale = Float.NaN))

        assertEquals(80f, resolvePharosNavRailWidthDp(1.0f), 0.01f)
        assertEquals(80f, resolvePharosNavRailWidthDp(Float.NaN), 0.01f)
        assertEquals(96f, resolvePharosNavRailWidthDp(1.3f), 0.01f)

        assertNull(formatPharosNavBadgeCount(0))
        assertNull(formatPharosNavBadgeCount(-4))
        assertEquals("7", formatPharosNavBadgeCount(7))
        assertEquals("99", formatPharosNavBadgeCount(99))
        assertEquals("99+", formatPharosNavBadgeCount(100))

        assertEquals("Up to date", resolveUpdateCheckSubtitle("  Up to date  ", "Never"))
        assertEquals("Never", resolveUpdateCheckSubtitle("   ", "Never"))
        assertEquals("Never", resolveUpdateCheckSubtitle(null, "Never"))

        assertEquals("2026-12-29", extractReleaseDate("2026-12-29T18:30:00Z"))
        assertEquals("2026-12-29", extractReleaseDate("2026-12-29 18:30"))
        assertEquals("2026-12-29", extractReleaseDate("  2026-12-29  "))
        assertEquals("", extractReleaseDate("   "))
    }

    @Test
    fun deadComponents_areDeletedAndHaveZeroCodeReferencesAcrossRepo() {
        val repoRoot = resolveRepoRoot()
        val supportBannerFile = File(repoRoot, "core/design/src/main/java/team/pharos/design/components/PharosSupportBanner.kt")
        val appLockGateFile = File(repoRoot, "core/design/src/main/java/team/pharos/design/security/PharosAppLockGate.kt")
        val markerFile = File(repoRoot, "core/design/src/main/java/team/pharos/design/PharosDesignMarker.kt")

        assertFalse("PharosSupportBanner.kt must be deleted", supportBannerFile.exists())
        assertFalse("PharosAppLockGate.kt must be deleted", appLockGateFile.exists())
        assertTrue("PharosDesignMarker.kt must still host PharosAppAccent", markerFile.exists())

        val markerSource = markerFile.readText(Charsets.UTF_8)
        assertTrue(
            "PharosDesignMarker.kt must keep enum class PharosAppAccent",
            Regex("""enum\s+class\s+PharosAppAccent\b""").containsMatchIn(markerSource)
        )

        val forbiddenRegex = Regex(
            """\b(PharosSupportBanner|PharosAppLockGate|PharosAppLockStrings|PharosDesignMarker|DESIGN_SYSTEM_VERSION)\b"""
        )
        val hits = mutableListOf<String>()
        repoRoot.walkTopDown()
            .onEnter { dir -> dir.name !in IGNORED_DIRS }
            .filter { file ->
                file.isFile &&
                    file.extension in SCANNED_EXTENSIONS &&
                    file.name != "DesignWave28Test.kt"
            }
            .forEach { file ->
                val text = file.readText(Charsets.UTF_8)
                val match = forbiddenRegex.find(text)
                if (match != null) {
                    val relative = file.relativeTo(repoRoot).invariantSeparatorsPath
                    hits.add("$relative (${match.value})")
                }
            }

        assertTrue(
            "Deleted design symbols must have 0 code references across repo, found: $hits",
            hits.isEmpty()
        )
    }

    @Test
    fun screenProtectionAndUpdateRows_enforceSubtitleMaxLinesSixAndZeroSingleLineTruncation() {
        val repoRoot = resolveRepoRoot()
        val filesWithExpectedRowCounts = listOf(
            "core/design/src/main/java/team/pharos/design/components/PharosScreenProtectionRow.kt" to 1,
            "core/design/src/main/java/team/pharos/design/components/PharosUpdateComponents.kt" to 4
        )
        val maxLinesOneRegex = Regex("""maxLines\s*=\s*1\b""")
        val softWrapFalseRegex = Regex("""softWrap\s*=\s*false\b""")
        val subtitleMaxSixRegex = Regex("""subtitleMaxLines\s*=\s*6\b""")
        val singleLineTitleFalseRegex = Regex("""singleLineTitle\s*=\s*false\b""")

        filesWithExpectedRowCounts.forEach { (relativePath, expectedRowCount) ->
            val source = File(repoRoot, relativePath).readText(Charsets.UTF_8)
            assertFalse("$relativePath must have 0 maxLines = 1", maxLinesOneRegex.containsMatchIn(source))
            assertFalse("$relativePath must have 0 softWrap = false", softWrapFalseRegex.containsMatchIn(source))

            val rowBlocks = extractCallBlocks(source, "PharosListRow")
            assertEquals(
                "$relativePath should contain $expectedRowCount PharosListRow calls",
                expectedRowCount,
                rowBlocks.size
            )
            rowBlocks.forEachIndexed { index, block ->
                assertTrue(
                    "$relativePath PharosListRow #$index must set subtitleMaxLines = 6",
                    subtitleMaxSixRegex.containsMatchIn(block)
                )
                assertTrue(
                    "$relativePath PharosListRow #$index must set singleLineTitle = false",
                    singleLineTitleFalseRegex.containsMatchIn(block)
                )
            }
        }

        val protectionSource = File(
            repoRoot,
            "core/design/src/main/java/team/pharos/design/components/PharosScreenProtectionRow.kt"
        ).readText(Charsets.UTF_8)
        assertTrue(protectionSource.contains("Role.Switch"))
        assertTrue(protectionSource.contains("onCheckedChange = null"))
        assertTrue(protectionSource.contains(".toggleable("))
    }

    @Test
    fun helpGuideSplitFiles_stayWithin800LinesAndAvoidTruncation() {
        val repoRoot = resolveRepoRoot()
        val componentsDir = File(repoRoot, "core/design/src/main/java/team/pharos/design/components")
        val guideFiles = componentsDir.listFiles()
            ?.filter { it.isFile && it.name.startsWith("PharosHelpGuide") && it.extension == "kt" }
            ?.sortedBy { it.name }
            .orEmpty()

        val expectedNames = setOf(
            "PharosHelpGuideComponents.kt",
            "PharosHelpGuideModels.kt",
            "PharosHelpGuideScreen.kt"
        )
        assertEquals(expectedNames, guideFiles.map { it.name }.toSet())

        val maxLinesOneRegex = Regex("""maxLines\s*=\s*1\b""")
        val softWrapFalseRegex = Regex("""softWrap\s*=\s*false\b""")
        val legacyIconRegex = Regex("""Icons\.Rounded\.(ArrowBack|ChevronRight)\b""")

        guideFiles.forEach { file ->
            val lines = file.readLines(Charsets.UTF_8)
            assertTrue(
                "${file.name} must be <= $MAX_HELP_GUIDE_LOC LOC, got ${lines.size}",
                lines.size in 1..MAX_HELP_GUIDE_LOC
            )
            val source = lines.joinToString("\n")
            assertFalse("${file.name} must have 0 maxLines = 1", maxLinesOneRegex.containsMatchIn(source))
            assertFalse("${file.name} must have 0 softWrap = false", softWrapFalseRegex.containsMatchIn(source))
            assertFalse("${file.name} must not use non-AutoMirrored ArrowBack/ChevronRight", legacyIconRegex.containsMatchIn(source))
        }

        val screenSource = File(componentsDir, "PharosHelpGuideScreen.kt").readText(Charsets.UTF_8)
        assertTrue("PharosHelpGuideScreen.kt must use stable key", screenSource.contains("key ="))
        assertTrue("PharosHelpGuideScreen.kt must use contentType", screenSource.contains("contentType ="))
    }

    @Test
    fun externalUrlGuardAllowsOfficialHttpsLinksAndBlocksCleartextOrHostileUris() {
        val allowed = listOf(
            SupportLinks.DONATION_URL,
            SupportLinks.REPO_URL,
            SupportLinks.ORG_URL,
            SupportLinks.PRIVACY_URL,
            "https://github.com/team-ph4r0s/PharosSuite"
        )
        for (url in allowed) {
            assertTrue("Expected HTTPS URL to be allowed: $url", isSafeExternalHttpsUrl(url))
        }

        val blocked = listOf(
            "",
            "   ",
            "http://github.com/team-ph4r0s",
            "http://app.lava.top/team_pharos",
            "javascript:alert(1)",
            "file:///etc/passwd",
            "content://team.pharos.provider/item",
            "intent://scan/#Intent;scheme=https;end",
            "https://user:pass@github.com/team-ph4r0s",
            "https://github.com./team-ph4r0s",
            "https://github.com:/team-ph4r0s",
            "https://github.com/a\\b",
            "https://github.com/a\nb",
            "https://github.com/a\u202Eb"
        )
        for (url in blocked) {
            assertFalse("Expected URL to be blocked: $url", isSafeExternalHttpsUrl(url))
        }
    }

    private fun extractCallBlocks(source: String, functionName: String): List<String> {
        val pattern = Regex("""\b$functionName\s*\(""")
        val blocks = mutableListOf<String>()
        pattern.findAll(source).forEach { match ->
            val openParenIndex = match.range.last
            var depth = 0
            var endIndex = openParenIndex
            for (index in openParenIndex until source.length) {
                when (source[index]) {
                    '(' -> depth++
                    ')' -> {
                        depth--
                        if (depth == 0) {
                            endIndex = index
                            break
                        }
                    }
                }
            }
            blocks.add(source.substring(openParenIndex, endIndex + 1))
        }
        return blocks
    }

    private fun resolveRepoRoot(): File {
        var current: File? = File(".").canonicalFile
        while (current != null) {
            if (File(current, "settings.gradle").exists() || File(current, "settings.gradle.kts").exists()) {
                return current
            }
            current = current.parentFile
        }
        error("Could not locate repository root from ${File(".").canonicalPath}")
    }

    private companion object {
        const val MAX_HELP_GUIDE_LOC = 800
        val IGNORED_DIRS = setOf(
            "build",
            ".git",
            "gitmeta",
            ".gradle",
            ".idea",
            ".kotlin",
            "node_modules",
            "graphify-out",
            "captures"
        )
        val SCANNED_EXTENSIONS = setOf("kt", "java", "xml", "kts", "pro", "gradle")
    }
}
