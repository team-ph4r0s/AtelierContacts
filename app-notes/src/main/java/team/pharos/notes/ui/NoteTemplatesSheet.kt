package team.pharos.notes.ui

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Architecture
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.notes.R

private const val TEMPLATE_ID_MEETING = "meeting_notes"
private const val TEMPLATE_ID_DAILY = "daily_journal"
private const val TEMPLATE_ID_PROJECT = "project_brief"
private const val TEMPLATE_ID_CHECKLIST = "checklist"
private const val TEMPLATE_ID_READING = "reading_notes"
private const val TEMPLATE_ID_ADR = "tech_adr"

private val IconPlateShape = RoundedCornerShape(PharosCornerRadius.chip)
private val IconPlateSize = 40.dp
private val TemplateIconSize = 20.dp
private val RowChevronSize = 18.dp
private val TemplateRowDividerIndent = 68.dp
private val TemplateRowMinHeight = 68.dp
private const val ACTION_COOLDOWN_MS = 450L

data class NoteTemplateSpec(
    val id: String,
    val titleRes: Int,
    val descRes: Int,
    val defaultTitle: String,
    val markdownBody: String,
    val defaultTags: List<String>,
)

@Composable
fun NoteTemplatesSheetContent(
    onSelectTemplate: (title: String, markdownBody: String, tags: List<String>) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    }
    val isRussian = locale.language.equals("ru", ignoreCase = true)
    val haptics = rememberPharosHaptics()

    var selectionCommitted by remember { mutableStateOf(false) }
    var lastDismissElapsedMs by remember { mutableLongStateOf(0L) }

    val handleSelectTemplate: (NoteTemplateSpec) -> Unit = { spec ->
        if (!selectionCommitted) {
            selectionCommitted = true
            haptics.tick()
            onSelectTemplate(spec.defaultTitle, spec.markdownBody, spec.defaultTags)
        }
    }

    val handleDismiss: () -> Unit = {
        val now = SystemClock.elapsedRealtime()
        if (!selectionCommitted && now - lastDismissElapsedMs >= ACTION_COOLDOWN_MS) {
            lastDismissElapsedMs = now
            onDismiss()
        }
    }

    val templates = remember(isRussian) { buildNoteTemplates(isRussian) }
    val everydayTemplates = remember(templates) {
        templates.filter { it.id in EverydayTemplateIds }
    }
    val workTemplates = remember(templates) {
        templates.filter { it.id in WorkTemplateIds }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding(),
    ) {
        TemplatesSheetHeader(onDismiss = handleDismiss)

        PharosInsetDivider(startIndent = PharosSpacing.md)

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false),
            contentPadding = PaddingValues(
                horizontal = PharosSpacing.md,
                vertical = PharosSpacing.sm,
            ),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
        ) {
            item(key = "everyday_group") {
                TemplateGroupSection(
                    title = stringResource(R.string.notes_templates_group_everyday),
                    templates = everydayTemplates,
                    enabled = !selectionCommitted,
                    onSelect = handleSelectTemplate,
                )
            }

            item(key = "work_group") {
                TemplateGroupSection(
                    title = stringResource(R.string.notes_templates_group_work),
                    templates = workTemplates,
                    enabled = !selectionCommitted,
                    onSelect = handleSelectTemplate,
                )
            }
        }
    }
}

@Composable
private fun TemplatesSheetHeader(onDismiss: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = PharosSpacing.md,
                end = PharosSpacing.xxs,
                top = PharosSpacing.xxs,
                bottom = PharosSpacing.xs,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.notes_templates_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(R.string.notes_templates_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(PharosSpacing.minTouchTarget),
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.notes_templates_close),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TemplateGroupSection(
    title: String,
    templates: List<NoteTemplateSpec>,
    enabled: Boolean,
    onSelect: (NoteTemplateSpec) -> Unit,
) {
    PharosGroupedSection(title = title) {
        templates.forEachIndexed { index, spec ->
            TemplateRow(
                spec = spec,
                enabled = enabled,
                onClick = { onSelect(spec) },
            )
            if (index < templates.lastIndex) {
                PharosInsetDivider(startIndent = TemplateRowDividerIndent)
            }
        }
    }
}

@Composable
private fun TemplateRow(
    spec: NoteTemplateSpec,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = TemplateRowMinHeight)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(IconPlateSize)
                .clip(IconPlateShape)
                .background(PharosTheme.colors.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = iconForTemplate(spec.id),
                contentDescription = null,
                tint = PharosTheme.colors.accentInk,
                modifier = Modifier.size(TemplateIconSize),
            )
        }

        Spacer(modifier = Modifier.width(PharosSpacing.sm))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = stringResource(spec.titleRes),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(spec.descRes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(modifier = Modifier.width(PharosSpacing.xs))

        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(RowChevronSize),
        )
    }
}

private val EverydayTemplateIds = setOf(
    TEMPLATE_ID_MEETING,
    TEMPLATE_ID_DAILY,
    TEMPLATE_ID_CHECKLIST,
)

private val WorkTemplateIds = setOf(
    TEMPLATE_ID_PROJECT,
    TEMPLATE_ID_READING,
    TEMPLATE_ID_ADR,
)

private fun iconForTemplate(id: String): ImageVector = when (id) {
    TEMPLATE_ID_MEETING -> Icons.Rounded.Groups
    TEMPLATE_ID_DAILY -> Icons.Rounded.Today
    TEMPLATE_ID_PROJECT -> Icons.Rounded.Description
    TEMPLATE_ID_CHECKLIST -> Icons.Rounded.Checklist
    TEMPLATE_ID_READING -> Icons.Rounded.MenuBook
    TEMPLATE_ID_ADR -> Icons.Rounded.Architecture
    else -> Icons.Rounded.Description
}

private fun buildNoteTemplates(isRussian: Boolean): List<NoteTemplateSpec> {
    val isoDate = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)
    return listOf(
        NoteTemplateSpec(
            id = TEMPLATE_ID_MEETING,
            titleRes = R.string.notes_templates_meeting_title,
            descRes = R.string.notes_templates_meeting_desc,
            defaultTitle = if (isRussian) "Заметки со встречи" else "Meeting notes",
            markdownBody = if (isRussian) {
                """
                Дата: $isoDate
                Участники:

                ## Повестка
                - 

                ## Решения
                - 

                ## Задачи
                - [ ] 
                """.trimIndent()
            } else {
                """
                Date: $isoDate
                Participants:

                ## Agenda
                - 

                ## Decisions
                - 

                ## Action items
                - [ ] 
                """.trimIndent()
            },
            defaultTags = if (isRussian) listOf("встреча") else listOf("meeting"),
        ),
        NoteTemplateSpec(
            id = TEMPLATE_ID_DAILY,
            titleRes = R.string.notes_templates_daily_title,
            descRes = R.string.notes_templates_daily_desc,
            defaultTitle = if (isRussian) "Дневник — $isoDate" else "Daily journal — $isoDate",
            markdownBody = if (isRussian) {
                """
                ## Фокус
                - 

                ## Журнал
                - 

                ## Итоги
                - 
                """.trimIndent()
            } else {
                """
                ## Focus
                - 

                ## Log
                - 

                ## Review
                - 
                """.trimIndent()
            },
            defaultTags = if (isRussian) listOf("дневник") else listOf("journal"),
        ),
        NoteTemplateSpec(
            id = TEMPLATE_ID_PROJECT,
            titleRes = R.string.notes_templates_project_title,
            descRes = R.string.notes_templates_project_desc,
            defaultTitle = if (isRussian) "Бриф проекта" else "Project brief",
            markdownBody = if (isRussian) {
                """
                > [!NOTE]
                > Краткое описание и текущий статус.

                ## Цель

                ## Объём работ
                - Входит:
                - Не входит:

                ## Этапы
                | Этап | Срок | Статус |
                | --- | --- | --- |
                | Старт |  | План |
                | Результат |  | План |
                """.trimIndent()
            } else {
                """
                > [!NOTE]
                > Brief overview and current status.

                ## Goal

                ## Scope
                - In scope:
                - Out of scope:

                ## Milestones
                | Milestone | Target | Status |
                | --- | --- | --- |
                | Kickoff |  | Planned |
                | Delivery |  | Planned |
                """.trimIndent()
            },
            defaultTags = if (isRussian) listOf("проект") else listOf("project"),
        ),
        NoteTemplateSpec(
            id = TEMPLATE_ID_CHECKLIST,
            titleRes = R.string.notes_templates_checklist_title,
            descRes = R.string.notes_templates_checklist_desc,
            defaultTitle = if (isRussian) "Список" else "Checklist",
            markdownBody = if (isRussian) {
                """
                ## Главное
                - [ ] 
                - [ ] 

                ## Позиции
                - [ ] 
                - [ ] 

                ## Перед выходом
                - [ ] 
                """.trimIndent()
            } else {
                """
                ## Essentials
                - [ ] 
                - [ ] 

                ## Items
                - [ ] 
                - [ ] 

                ## Before leaving
                - [ ] 
                """.trimIndent()
            },
            defaultTags = if (isRussian) listOf("список") else listOf("checklist"),
        ),
        NoteTemplateSpec(
            id = TEMPLATE_ID_READING,
            titleRes = R.string.notes_templates_reading_title,
            descRes = R.string.notes_templates_reading_desc,
            defaultTitle = if (isRussian) "Заметки по книге" else "Reading notes",
            markdownBody = if (isRussian) {
                """
                Автор / Источник:
                Дата: $isoDate
                Статус: Читаю

                ## Краткое содержание

                ## Ключевые идеи
                - 

                ## Цитаты
                > 

                ## Выводы
                - 

                ## Связанные заметки
                - 
                """.trimIndent()
            } else {
                """
                Author / Source:
                Date: $isoDate
                Status: Reading

                ## Summary

                ## Key ideas
                - 

                ## Quotes
                > 

                ## Takeaways
                - 

                ## Related notes
                - 
                """.trimIndent()
            },
            defaultTags = if (isRussian) listOf("чтение") else listOf("reading"),
        ),
        NoteTemplateSpec(
            id = TEMPLATE_ID_ADR,
            titleRes = R.string.notes_templates_adr_title,
            descRes = R.string.notes_templates_adr_desc,
            defaultTitle = if (isRussian) "ADR — Название решения" else "ADR — Decision title",
            markdownBody = if (isRussian) {
                """
                Статус: Предложено
                Дата: $isoDate

                ## Контекст

                ## Решение

                ## Последствия
                - Плюсы:
                - Компромиссы:
                """.trimIndent()
            } else {
                """
                Status: Proposed
                Date: $isoDate

                ## Context

                ## Decision

                ## Consequences
                - Positive:
                - Trade-offs:
                """.trimIndent()
            },
            defaultTags = listOf("adr"),
        ),
    )
}
