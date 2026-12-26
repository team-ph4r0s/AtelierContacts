package team.pharos.notes.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.delay
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing

private val CardBorderWidth = 0.5.dp
private val ActionIconSize = 18.dp
private val SheetListMaxHeight = 520.dp
private const val COPIED_FEEDBACK_DURATION_MS = 1800L

private data class MarkdownSnippetItem(
    val id: String,
    val title: String,
    val description: String,
    val syntax: String,
    val keywords: List<String> = emptyList()
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MarkdownCheatSheetBottomSheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onInsertSnippet: ((String) -> Unit)? = null,
    onCopyFeedback: ((String) -> Unit)? = null
) {
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val haptics = rememberPharosHaptics()
    val isRu = remember(configuration) {
        val locale = if (configuration.locales.isEmpty) {
            Locale.getDefault()
        } else {
            configuration.locales[0]
        }
        locale.language.equals("ru", ignoreCase = true)
    }

    val allSnippets = remember(isRu) {
        if (isRu) buildRussianMarkdownSnippets() else buildEnglishMarkdownSnippets()
    }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var lastCopiedId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(lastCopiedId) {
        if (lastCopiedId != null) {
            delay(COPIED_FEEDBACK_DURATION_MS)
            lastCopiedId = null
        }
    }

    val filteredSnippets = remember(allSnippets, searchQuery) {
        val needle = searchQuery.trim().lowercase(Locale.ROOT)
        if (needle.isEmpty()) {
            allSnippets
        } else {
            allSnippets.filter { item ->
                item.title.lowercase(Locale.ROOT).contains(needle) ||
                    item.description.lowercase(Locale.ROOT).contains(needle) ||
                    item.syntax.lowercase(Locale.ROOT).contains(needle) ||
                    item.keywords.any { it.lowercase(Locale.ROOT).contains(needle) }
            }
        }
    }

    val sheetTitle = if (isRu) "Справочник Markdown" else "Markdown cheat sheet"
    val sheetSubtitle = if (isRu) {
        "Нажмите «Копировать» или вставьте пример в заметку"
    } else {
        "Copy a snippet or insert it directly when editing"
    }
    val searchPlaceholder = if (isRu) "Найти синтаксис…" else "Filter snippets…"
    val clearSearchCd = if (isRu) "Очистить поиск" else "Clear search"
    val closeCd = if (isRu) "Закрыть" else "Close"
    val copyLabel = if (isRu) "Копировать" else "Copy"
    val copiedLabel = if (isRu) "Скопировано" else "Copied"
    val insertLabel = if (isRu) "Вставить" else "Insert"
    val emptyTitle = if (isRu) "Ничего не найдено" else "No matching snippets"
    val emptyHint = if (isRu) {
        "Попробуйте другой запрос или очистите фильтр"
    } else {
        "Try another keyword or clear the filter"
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = PharosSpacing.screenHorizontal, end = PharosSpacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = sheetTitle,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = sheetSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = {
                        haptics.tick()
                        onDismiss()
                    },
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = closeCd,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(PharosSpacing.sm))

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(text = searchPlaceholder) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                trailingIcon = if (searchQuery.isNotEmpty()) {
                    {
                        IconButton(
                            onClick = {
                                haptics.tick()
                                searchQuery = ""
                            },
                            modifier = Modifier.size(PharosSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = clearSearchCd,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    null
                },
                singleLine = true,
                shape = RoundedCornerShape(PharosCornerRadius.control),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PharosSpacing.screenHorizontal)
            )

            Spacer(modifier = Modifier.height(PharosSpacing.sm))

            if (filteredSnippets.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PharosSpacing.xl, vertical = PharosSpacing.xxl),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SearchOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = emptyTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = emptyHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = SheetListMaxHeight),
                    contentPadding = PaddingValues(
                        start = PharosSpacing.screenHorizontal,
                        end = PharosSpacing.screenHorizontal,
                        top = PharosSpacing.xxs,
                        bottom = PharosSpacing.lg
                    ),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
                ) {
                    items(filteredSnippets, key = { it.id }) { item ->
                        val isCopied = lastCopiedId == item.id
                        MarkdownSnippetCard(
                            item = item,
                            isCopied = isCopied,
                            copyLabel = copyLabel,
                            copiedLabel = copiedLabel,
                            insertLabel = insertLabel,
                            onCopy = {
                                haptics.confirm()
                                copySnippetToClipboard(context, item.title, item.syntax)
                                lastCopiedId = item.id
                                onCopyFeedback?.invoke(item.syntax)
                            },
                            onInsert = if (onInsertSnippet != null) {
                                {
                                    haptics.confirm()
                                    onInsertSnippet(item.syntax)
                                    onDismiss()
                                }
                            } else {
                                null
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MarkdownSnippetCard(
    item: MarkdownSnippetItem,
    isCopied: Boolean,
    copyLabel: String,
    copiedLabel: String,
    insertLabel: String,
    onCopy: () -> Unit,
    onInsert: (() -> Unit)?
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PharosCornerRadius.control),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(CardBorderWidth, PharosTheme.colors.hairline),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PharosSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = item.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        color = PharosTheme.colors.surfaceSubtle,
                        shape = RoundedCornerShape(PharosCornerRadius.chip)
                    )
                    .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs)
            ) {
                Text(
                    text = item.syntax,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onCopy,
                    modifier = Modifier.defaultMinSize(
                        minWidth = PharosSpacing.minTouchTarget,
                        minHeight = PharosSpacing.minTouchTarget
                    )
                ) {
                    Icon(
                        imageVector = if (isCopied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        tint = if (isCopied) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(ActionIconSize)
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                    Text(
                        text = if (isCopied) copiedLabel else copyLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isCopied) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (onInsert != null) {
                    TextButton(
                        onClick = onInsert,
                        modifier = Modifier.defaultMinSize(
                            minWidth = PharosSpacing.minTouchTarget,
                            minHeight = PharosSpacing.minTouchTarget
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = PharosTheme.colors.accentInk,
                            modifier = Modifier.size(ActionIconSize)
                        )
                        Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                        Text(
                            text = insertLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = PharosTheme.colors.accentInk
                        )
                    }
                }
            }
        }
    }
}

private fun copySnippetToClipboard(context: Context, label: String, syntax: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, syntax))
}

private fun buildEnglishMarkdownSnippets(): List<MarkdownSnippetItem> = listOf(
    MarkdownSnippetItem(
        id = "h1",
        title = "Heading 1",
        description = "Top-level document title",
        syntax = "# Heading",
        keywords = listOf("h1", "title", "header")
    ),
    MarkdownSnippetItem(
        id = "h2",
        title = "Heading 2",
        description = "Major section heading",
        syntax = "## Section",
        keywords = listOf("h2", "section", "header")
    ),
    MarkdownSnippetItem(
        id = "h3",
        title = "Heading 3",
        description = "Subsection heading",
        syntax = "### Subsection",
        keywords = listOf("h3", "sub", "header")
    ),
    MarkdownSnippetItem(
        id = "bold",
        title = "Bold",
        description = "Strong emphasis",
        syntax = "**bold text**",
        keywords = listOf("strong", "weight")
    ),
    MarkdownSnippetItem(
        id = "italic",
        title = "Italic",
        description = "Subtle slanted emphasis",
        syntax = "*italic text*",
        keywords = listOf("em", "slant")
    ),
    MarkdownSnippetItem(
        id = "bold_italic",
        title = "Bold & italic",
        description = "Combined strong and italic emphasis",
        syntax = "***bold italic***",
        keywords = listOf("both", "strong", "em")
    ),
    MarkdownSnippetItem(
        id = "strikethrough",
        title = "Strikethrough",
        description = "Cross out outdated or completed text",
        syntax = "~~deleted text~~",
        keywords = listOf("strike", "cross", "remove")
    ),
    MarkdownSnippetItem(
        id = "checklist",
        title = "Checklist",
        description = "Interactive task item",
        syntax = "- [ ] Task item\n- [x] Completed item",
        keywords = listOf("todo", "checkbox", "task")
    ),
    MarkdownSnippetItem(
        id = "bullet_list",
        title = "Bullet list",
        description = "Unordered list items",
        syntax = "- First item\n- Second item",
        keywords = listOf("list", "unordered", "bullets")
    ),
    MarkdownSnippetItem(
        id = "numbered_list",
        title = "Numbered list",
        description = "Ordered step-by-step list",
        syntax = "1. First step\n2. Second step",
        keywords = listOf("ordered", "numbers", "steps")
    ),
    MarkdownSnippetItem(
        id = "quote",
        title = "Blockquote",
        description = "Indented quotation block",
        syntax = "> Quoted text",
        keywords = listOf("citation", "blockquote")
    ),
    MarkdownSnippetItem(
        id = "callout_note",
        title = "Callout: NOTE",
        description = "Highlighted informational note",
        syntax = "> [!NOTE] Note title\n> Helpful context goes here.",
        keywords = listOf("callout", "info", "admonition", "note")
    ),
    MarkdownSnippetItem(
        id = "callout_warning",
        title = "Callout: WARNING",
        description = "Highlighted caution banner",
        syntax = "> [!WARNING] Warning title\n> Important detail to check.",
        keywords = listOf("callout", "warn", "caution", "alert")
    ),
    MarkdownSnippetItem(
        id = "inline_code",
        title = "Inline code",
        description = "Monospace command or identifier",
        syntax = "`code`",
        keywords = listOf("monospace", "backtick", "command")
    ),
    MarkdownSnippetItem(
        id = "code_block",
        title = "Code block",
        description = "Multi-line fenced code snippet",
        syntax = "```kotlin\nval greeting = \"Hello\"\n```",
        keywords = listOf("fence", "multiline", "snippet", "pre")
    ),
    MarkdownSnippetItem(
        id = "link",
        title = "Web link",
        description = "Clickable external link",
        syntax = "[Link label](https://example.com)",
        keywords = listOf("url", "hyperlink", "web")
    ),
    MarkdownSnippetItem(
        id = "table",
        title = "Table",
        description = "Structured rows and aligned columns",
        syntax = "| Column A | Column B |\n| :--- | ---: |\n| Item | 1 |",
        keywords = listOf("grid", "columns", "rows", "pipe")
    ),
    MarkdownSnippetItem(
        id = "wikilink",
        title = "Wikilink",
        description = "Link to another note by title",
        syntax = "[[Note title]]",
        keywords = listOf("internal", "backlink", "graph", "alias")
    ),
    MarkdownSnippetItem(
        id = "wikilink_alias",
        title = "Wikilink with alias",
        description = "Internal link with custom label text",
        syntax = "[[Note title|display label]]",
        keywords = listOf("internal", "alias", "label", "graph")
    ),
    MarkdownSnippetItem(
        id = "divider",
        title = "Horizontal divider",
        description = "Clean visual break between sections",
        syntax = "---",
        keywords = listOf("hr", "line", "separator")
    )
)

private fun buildRussianMarkdownSnippets(): List<MarkdownSnippetItem> = listOf(
    MarkdownSnippetItem(
        id = "h1",
        title = "Заголовок 1",
        description = "Главный заголовок заметки",
        syntax = "# Заголовок",
        keywords = listOf("h1", "название", "титул")
    ),
    MarkdownSnippetItem(
        id = "h2",
        title = "Заголовок 2",
        description = "Заголовок крупного раздела",
        syntax = "## Раздел",
        keywords = listOf("h2", "секция", "раздел")
    ),
    MarkdownSnippetItem(
        id = "h3",
        title = "Заголовок 3",
        description = "Подзаголовок внутри раздела",
        syntax = "### Подраздел",
        keywords = listOf("h3", "подраздел")
    ),
    MarkdownSnippetItem(
        id = "bold",
        title = "Жирный текст",
        description = "Усиленный акцент",
        syntax = "**жирный текст**",
        keywords = listOf("выделение", "полужирный", "bold")
    ),
    MarkdownSnippetItem(
        id = "italic",
        title = "Курсив",
        description = "Лёгкий наклонный акцент",
        syntax = "*курсив*",
        keywords = listOf("наклонный", "italic")
    ),
    MarkdownSnippetItem(
        id = "bold_italic",
        title = "Жирный и курсив",
        description = "Совмещённое выделение",
        syntax = "***жирный курсив***",
        keywords = listOf("оба", "bold", "italic")
    ),
    MarkdownSnippetItem(
        id = "strikethrough",
        title = "Зачёркнутый текст",
        description = "Отметить неактуальный фрагмент",
        syntax = "~~старый текст~~",
        keywords = listOf("перечеркнуть", "удалить", "strike")
    ),
    MarkdownSnippetItem(
        id = "checklist",
        title = "Список задач",
        description = "Интерактивный чек-лист с флажками",
        syntax = "- [ ] Задача\n- [x] Выполнено",
        keywords = listOf("чек-лист", "флажок", "задача", "todo")
    ),
    MarkdownSnippetItem(
        id = "bullet_list",
        title = "Маркированный список",
        description = "Неупорядоченный список пунктов",
        syntax = "- Первый пункт\n- Второй пункт",
        keywords = listOf("список", "маркеры", "пункты")
    ),
    MarkdownSnippetItem(
        id = "numbered_list",
        title = "Нумерованный список",
        description = "Последовательные шаги",
        syntax = "1. Первый шаг\n2. Второй шаг",
        keywords = listOf("номера", "шаги", "порядок")
    ),
    MarkdownSnippetItem(
        id = "quote",
        title = "Цитата",
        description = "Выделенный блок с отступом",
        syntax = "> Текст цитаты",
        keywords = listOf("выдержка", "quote")
    ),
    MarkdownSnippetItem(
        id = "callout_note",
        title = "Врезка: NOTE",
        description = "Заметный информационный блок",
        syntax = "> [!NOTE] Заголовок\n> Полезное пояснение к тексту.",
        keywords = listOf("врезка", "примечание", "callout", "note")
    ),
    MarkdownSnippetItem(
        id = "callout_warning",
        title = "Врезка: WARNING",
        description = "Предупреждение с акцентом",
        syntax = "> [!WARNING] Внимание\n> Важная деталь, которую стоит проверить.",
        keywords = listOf("врезка", "предупреждение", "warning", "callout")
    ),
    MarkdownSnippetItem(
        id = "inline_code",
        title = "Встроенный код",
        description = "Команда или термин внутри строки",
        syntax = "`код`",
        keywords = listOf("моноширинный", "команда", "code")
    ),
    MarkdownSnippetItem(
        id = "code_block",
        title = "Блок кода",
        description = "Многострочный фрагмент кода",
        syntax = "```kotlin\nval greeting = \"Привет\"\n```",
        keywords = listOf("многострочный", "сниппет", "code")
    ),
    MarkdownSnippetItem(
        id = "link",
        title = "Веб-ссылка",
        description = "Кликабельная внешняя ссылка",
        syntax = "[Текст ссылки](https://example.com)",
        keywords = listOf("url", "ссылка", "сайт")
    ),
    MarkdownSnippetItem(
        id = "table",
        title = "Таблица",
        description = "Строки и выровненные столбцы",
        syntax = "| Колонка A | Колонка B |\n| :--- | ---: |\n| Значение | 1 |",
        keywords = listOf("колонки", "строки", "сетка", "table")
    ),
    MarkdownSnippetItem(
        id = "wikilink",
        title = "Вики-ссылка",
        description = "Переход к другой заметке по названию",
        syntax = "[[Название заметки]]",
        keywords = listOf("связь", "граф", "обратные ссылки", "wikilink")
    ),
    MarkdownSnippetItem(
        id = "wikilink_alias",
        title = "Вики-ссылка с подписью",
        description = "Внутренняя ссылка со своим текстом",
        syntax = "[[Название заметки|текст ссылки]]",
        keywords = listOf("псевдоним", "связь", "граф", "wikilink")
    ),
    MarkdownSnippetItem(
        id = "divider",
        title = "Разделитель",
        description = "Горизонтальная линия между разделами",
        syntax = "---",
        keywords = listOf("линия", "черта", "divider")
    )
)
