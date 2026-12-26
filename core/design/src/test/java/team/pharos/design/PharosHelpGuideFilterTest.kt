package team.pharos.design

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.design.components.PharosCalloutTone
import team.pharos.design.components.PharosGuideCallout
import team.pharos.design.components.PharosGuideCodeExample
import team.pharos.design.components.PharosGuideItem
import team.pharos.design.components.PharosGuideSection
import team.pharos.design.components.PharosGuideTable
import team.pharos.design.components.filterGuideSections

class PharosHelpGuideFilterTest {

    private val sampleSections = listOf(
        PharosGuideSection(
            id = "basics",
            title = "Basics",
            summary = "Getting started with templates",
            items = listOf(
                PharosGuideItem(
                    id = "vars",
                    title = "Variables",
                    body = "Insert dynamic placeholders into your message.",
                    keywords = listOf("placeholder", "шаблон"),
                    codeExamples = listOf(
                        PharosGuideCodeExample(
                            label = "Greeting snippet",
                            code = "Hello, {{first_name}}!",
                            caption = "Falls back to empty when missing"
                        )
                    )
                ),
                PharosGuideItem(
                    id = "backup",
                    title = "Резервное копирование",
                    body = "Экспортируйте контакты в локальный файл.",
                    callout = PharosGuideCallout(
                        title = "Внимание",
                        body = "Храните архив в надёжном месте.",
                        tone = PharosCalloutTone.CAUTION
                    )
                )
            )
        ),
        PharosGuideSection(
            id = "reference",
            title = "Reference",
            items = listOf(
                PharosGuideItem(
                    id = "formats",
                    title = "Supported formats",
                    body = "Standard import and export formats.",
                    table = PharosGuideTable(
                        headers = listOf("Format", "Version"),
                        rows = listOf(
                            listOf("vCard", "3.0 / 4.0"),
                            listOf("CSV", "RFC 4180")
                        ),
                        caption = "Recommended: vCard 4.0"
                    )
                )
            )
        )
    )

    @Test
    fun blankQueryReturnsAllSectionsUnchanged() {
        assertEquals(sampleSections, filterGuideSections(sampleSections, ""))
        assertEquals(sampleSections, filterGuideSections(sampleSections, "   "))
    }

    @Test
    fun matchesSectionTitleAndKeepsAllItems() {
        val result = filterGuideSections(sampleSections, "basics")
        assertEquals(1, result.size)
        assertEquals("basics", result.first().id)
        assertEquals(2, result.first().items.size)
    }

    @Test
    fun matchesItemCodeExampleCaseInsensitive() {
        val result = filterGuideSections(sampleSections, "FIRST_NAME")
        assertEquals(1, result.size)
        assertEquals(listOf("vars"), result.first().items.map { it.id })
    }

    @Test
    fun matchesItemTableContent() {
        val result = filterGuideSections(sampleSections, "rfc 4180")
        assertEquals(1, result.size)
        assertEquals(listOf("formats"), result.first().items.map { it.id })
    }

    @Test
    fun matchesItemCalloutInCyrillicCaseInsensitive() {
        val result = filterGuideSections(sampleSections, "НАДЁЖНОМ МЕСТЕ")
        assertEquals(1, result.size)
        assertEquals(listOf("backup"), result.first().items.map { it.id })
    }

    @Test
    fun matchesItemKeywordInCyrillic() {
        val result = filterGuideSections(sampleSections, "ШАБЛОН")
        assertEquals(1, result.size)
        assertEquals(listOf("vars"), result.first().items.map { it.id })
    }

    @Test
    fun returnsEmptyListWhenNoMatch() {
        assertTrue(filterGuideSections(sampleSections, "nonexistent-token-xyz").isEmpty())
    }
}
