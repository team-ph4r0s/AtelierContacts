package team.pharos.notes.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import java.util.Locale
import team.pharos.design.components.PharosCalloutTone
import team.pharos.design.components.PharosGuideCallout
import team.pharos.design.components.PharosGuideCodeExample
import team.pharos.design.components.PharosGuideItem
import team.pharos.design.components.PharosGuideSection
import team.pharos.design.components.PharosGuideTable
import team.pharos.design.components.PharosHelpGuideScreen

@Composable
fun NotesHelpGuideScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val configuration = LocalConfiguration.current
    val isRu = remember(configuration) {
        val locale = if (configuration.locales.isEmpty) {
            Locale.getDefault()
        } else {
            configuration.locales[0]
        }
        locale.language.equals("ru", ignoreCase = true)
    }
    val sections = remember(isRu) {
        if (isRu) buildRussianGuideSections() else buildEnglishGuideSections()
    }

    PharosHelpGuideScreen(
        title = if (isRu) "Справка и руководство" else "Help & guide",
        subtitle = "PharosNotes",
        sections = sections,
        onBack = onBack,
        modifier = modifier
    )
}

private fun buildEnglishGuideSections(): List<PharosGuideSection> = listOf(
    gettingStartedSectionEn(),
    markdownGuideSectionEn(),
    wikilinksAndGraphSectionEn(),
    lockedNotesSectionEn(),
    attachmentsSectionEn(),
    exportAndBackupSectionEn(),
    privacyAndEditionsSectionEn()
)

private fun buildRussianGuideSections(): List<PharosGuideSection> = listOf(
    gettingStartedSectionRu(),
    markdownGuideSectionRu(),
    wikilinksAndGraphSectionRu(),
    lockedNotesSectionRu(),
    attachmentsSectionRu(),
    exportAndBackupSectionRu(),
    privacyAndEditionsSectionRu()
)

private fun gettingStartedSectionEn() = PharosGuideSection(
    id = "getting_started",
    title = "Getting started",
    summary = "Notes, notebooks, tags, pinning, archiving, and safe saving",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "organization",
            title = "Notebooks, tags, pinning & archive",
            body = "Organize notes into color-coded notebooks on the Notebooks tab, and add inline or card tags like #work or #ideas for quick filtering. " +
                "Pin important notes so they stay at the top of your list, and archive finished notes to keep your workspace calm without deleting them.",
            keywords = listOf("notes", "notebooks", "tags", "pin", "pinned", "archive", "filter", "sort", "start", "masonry", "grid")
        ),
        PharosGuideItem(
            id = "trash_and_saving",
            title = "Trash retention & rapid-save safety",
            body = "Changes are saved automatically as you write and flushed when you close the editor or leave the app, so rapid typing and fast switching stay safe. " +
                "Notes moved to Trash stay recoverable for 30 days before permanent removal.",
            keywords = listOf("save", "autosave", "rapid", "safety", "trash", "restore", "delete", "30 days", "history", "revision")
        ),
        PharosGuideItem(
            id = "templates",
            title = "Ready-made templates",
            body = "Tap the template button in the top bar of the Notes tab to start from a structured meeting note, checklist, daily log, or journal layout.",
            keywords = listOf("template", "meeting", "checklist", "daily", "journal", "new note")
        )
    )
)

private fun gettingStartedSectionRu() = PharosGuideSection(
    id = "getting_started",
    title = "Начало работы",
    summary = "Заметки, блокноты, теги, закрепление, архив и безопасное сохранение",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "organization",
            title = "Блокноты, теги, закрепление и архив",
            body = "Раскладывайте заметки по цветным блокнотам на вкладке «Блокноты» и добавляйте теги вроде #работа или #идеи для быстрой фильтрации. " +
                "Закрепляйте важные записи вверху списка, а завершённые убирайте в архив — они сохранятся, но не будут мешать.",
            keywords = listOf("заметки", "блокноты", "теги", "закрепить", "архив", "фильтр", "сортировка", "сетка")
        ),
        PharosGuideItem(
            id = "trash_and_saving",
            title = "Корзина на 30 дней и быстрое сохранение",
            body = "Текст сохраняется автоматически во время набора и дополнительно фиксируется при закрытии редактора, чтобы ничего не потерялось при быстром переключении. " +
                "Удалённые заметки остаются в корзине 30 дней и могут быть восстановлены.",
            keywords = listOf("сохранение", "автосохранение", "быстро", "корзина", "восстановить", "удалить", "30 дней", "история", "версии")
        ),
        PharosGuideItem(
            id = "templates",
            title = "Готовые шаблоны",
            body = "Нажмите кнопку шаблонов в верхней панели вкладки «Заметки», чтобы быстро создать заметку для встречи, список дел или дневниковую запись.",
            keywords = listOf("шаблон", "встреча", "чек-лист", "дневник", "новая заметка")
        )
    )
)

private fun markdownGuideSectionEn() = PharosGuideSection(
    id = "markdown_guide",
    title = "Markdown",
    summary = "Formatting guide: headings, emphasis, lists, checklists, callouts, code, links, and tables",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "markdown_table",
            title = "Formatting reference",
            body = "Write plain Markdown in the editor and switch to preview anytime to see formatted text. " +
                "You can also open the searchable Markdown reference sheet to copy ready-to-use snippets.",
            keywords = listOf(
                "markdown", "heading", "h1", "h2", "h3", "h4", "h5", "h6",
                "bold", "italic", "strikethrough", "code", "checklist", "todo",
                "quote", "callout", "link", "table", "divider"
            ),
            table = PharosGuideTable(
                headers = listOf("Element", "Syntax", "Result"),
                rows = listOf(
                    listOf("Headings (H1–H6)", "# Title … ###### Small", "Section headings from level 1 to 6"),
                    listOf("Bold", "**bold text**", "Strong emphasis"),
                    listOf("Italic", "*italic text*", "Slanted emphasis"),
                    listOf("Bold + italic", "***both***", "Strong slanted emphasis"),
                    listOf("Strikethrough", "~~old text~~", "Crossed-out text"),
                    listOf("Inline code", "`command`", "Monospace snippet inside a line"),
                    listOf("Checklist", "- [ ] Task / - [x] Done", "Interactive checkboxes"),
                    listOf("Bullet list", "- Item", "Unordered list with optional indentation"),
                    listOf("Numbered list", "1. First", "Ordered list"),
                    listOf("Blockquote", "> Quoted line", "Indented quote block"),
                    listOf("Callouts", "> [!NOTE], [!TIP], [!IMPORTANT], [!WARNING], [!CAUTION]", "Highlighted note or warning box"),
                    listOf("Web link", "[Label](https://example.com)", "Clickable link"),
                    listOf("Divider", "---", "Horizontal separating line")
                ),
                caption = "Scroll horizontally to see every column."
            )
        ),
        PharosGuideItem(
            id = "markdown_blocks",
            title = "Code blocks, callouts & tables",
            body = "Use fenced blocks for multi-line code, callouts for highlighted context, and pipes for structured tables.",
            keywords = listOf("code block", "fence", "callout", "note", "tip", "warning", "table", "pipe", "syntax"),
            codeExamples = listOf(
                PharosGuideCodeExample(
                    label = "Headings & emphasis",
                    code = "# Main heading\n## Section\n### Subsection\n\n**Bold**, *italic*, ***both***, ~~done~~, and `inline code`."
                ),
                PharosGuideCodeExample(
                    label = "Checklist & nested list",
                    code = "- [x] Plan outline\n- [ ] Write draft\n  - Keep paragraphs clear"
                ),
                PharosGuideCodeExample(
                    label = "Callouts",
                    code = "> [!NOTE] Context\n> Helpful background detail.\n\n> [!WARNING] Heads up\n> Double-check before deleting."
                ),
                PharosGuideCodeExample(
                    label = "Fenced code block",
                    code = "```kotlin\nfun greet(name: String) = \"Hello, \$name\"\n```"
                ),
                PharosGuideCodeExample(
                    label = "Table",
                    code = "| Column | Value |\n| :--- | ---: |\n| Notes | 12 |\n| Tags | 4 |"
                )
            )
        )
    )
)

private fun markdownGuideSectionRu() = PharosGuideSection(
    id = "markdown_guide",
    title = "Markdown",
    summary = "Форматирование: заголовки, стили текста, списки, задачи, врезки, код, ссылки и таблицы",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "markdown_table",
            title = "Шпаргалка по разметке",
            body = "Пишите в обычном Markdown и переключайтесь в режим просмотра, чтобы увидеть оформленный текст. " +
                "Готовые фрагменты также удобно копировать из справочника Markdown.",
            keywords = listOf(
                "markdown", "заголовок", "h1", "h2", "h3", "h4", "h5", "h6",
                "жирный", "курсив", "зачёркнутый", "код", "список", "чек-лист",
                "цитата", "врезка", "ссылка", "таблица", "разделитель"
            ),
            table = PharosGuideTable(
                headers = listOf("Элемент", "Синтаксис", "Результат"),
                rows = listOf(
                    listOf("Заголовки (H1–H6)", "# Заголовок … ###### Мелкий", "Уровни заголовков от 1 до 6"),
                    listOf("Жирный", "**жирный текст**", "Усиленное выделение"),
                    listOf("Курсив", "*курсив*", "Наклонное выделение"),
                    listOf("Жирный и курсив", "***оба стиля***", "Жирный курсив"),
                    listOf("Зачёркнутый", "~~старый текст~~", "Перечёркнутый текст"),
                    listOf("Встроенный код", "`команда`", "Моноширинный фрагмент в строке"),
                    listOf("Список задач", "- [ ] Дело / - [x] Готово", "Интерактивные флажки"),
                    listOf("Маркированный список", "- Пункт", "Список с возможностью вложенности"),
                    listOf("Нумерованный список", "1. Первый", "Пронумерованный список"),
                    listOf("Цитата", "> Строка цитаты", "Выделенный блок цитаты"),
                    listOf("Врезки", "> [!NOTE], [!TIP], [!IMPORTANT], [!WARNING], [!CAUTION]", "Выделенная заметка или предупреждение"),
                    listOf("Ссылка", "[Название](https://example.com)", "Кликабельная ссылка"),
                    listOf("Разделитель", "---", "Горизонтальная линия")
                ),
                caption = "Прокрутите таблицу в сторону, чтобы увидеть все столбцы."
            )
        ),
        PharosGuideItem(
            id = "markdown_blocks",
            title = "Блоки кода, врезки и таблицы",
            body = "Используйте тройные обратные апострофы для многострочного кода, врезки для акцентов и вертикальную черту для таблиц.",
            keywords = listOf("блок кода", "врезка", "примечание", "совет", "предупреждение", "таблица", "примеры"),
            codeExamples = listOf(
                PharosGuideCodeExample(
                    label = "Заголовки и выделение",
                    code = "# Главный заголовок\n## Раздел\n### Подраздел\n\n**Жирный**, *курсив*, ***оба***, ~~готово~~ и `код`."
                ),
                PharosGuideCodeExample(
                    label = "Список задач и вложенность",
                    code = "- [x] Составить план\n- [ ] Написать черновик\n  - Короткие абзацы"
                ),
                PharosGuideCodeExample(
                    label = "Врезки",
                    code = "> [!NOTE] Пояснение\n> Полезная деталь к теме.\n\n> [!WARNING] Внимание\n> Проверьте данные перед удалением."
                ),
                PharosGuideCodeExample(
                    label = "Блок кода",
                    code = "```kotlin\nfun greet(name: String) = \"Привет, \$name\"\n```"
                ),
                PharosGuideCodeExample(
                    label = "Таблица",
                    code = "| Колонка | Значение |\n| :--- | ---: |\n| Заметки | 12 |\n| Теги | 4 |"
                )
            )
        )
    )
)

private fun wikilinksAndGraphSectionEn() = PharosGuideSection(
    id = "wikilinks_graph",
    title = "Links & graph",
    summary = "Wikilinks, backlinks, colored graph edges, and relation labels",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "wikilinks",
            title = "Internal links & display aliases",
            body = "Link to another note by writing its title inside double square brackets. " +
                "Use a vertical bar to show custom label text while keeping the link aimed at the target note. " +
                "Tapping a link to a title that does not exist yet creates a new note with that title.",
            keywords = listOf("wikilink", "wikilinks", "link", "alias", "double brackets", "connect", "notes"),
            codeExamples = listOf(
                PharosGuideCodeExample(
                    label = "Standard wikilink",
                    code = "[[Project plan]]"
                ),
                PharosGuideCodeExample(
                    label = "Wikilink with custom label",
                    code = "[[Project plan|see the roadmap]]"
                )
            )
        ),
        PharosGuideItem(
            id = "backlinks_and_graph",
            title = "Backlinks, graph & colored links",
            body = "Open the graph from the Notes top bar, from Settings, or from inside any note editor to see every outgoing link and incoming backlink. " +
                "Switch edge color modes between Auto, By Tag, By Notebook, and Direction (Incoming, Outgoing, Mutual), and tap legend pills to highlight matching links. " +
                "Edit an individual link's style to assign a color preset (Default, Contact, Project, Idea, Task, Reference, or Important) and a short relation label. " +
                "Tap any node to jump straight to that note.",
            keywords = listOf("backlink", "backlinks", "graph", "network", "connections", "map", "links", "color", "colored", "edge", "mode", "preset", "relation", "label", "tag", "notebook", "direction")
        )
    )
)

private fun wikilinksAndGraphSectionRu() = PharosGuideSection(
    id = "wikilinks_graph",
    title = "Граф связей",
    summary = "Вики-ссылки, обратные ссылки, цветные связи и подписи отношений",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "wikilinks",
            title = "Внутренние ссылки и псевдонимы",
            body = "Чтобы сослаться на другую заметку, укажите её название в двойных квадратных скобках. " +
                "Через вертикальную черту можно задать удобный текст ссылки, сохранив переход к нужной записи. " +
                "Если заметки с таким названием ещё нет, нажатие создаст её автоматически.",
            keywords = listOf("вики-ссылка", "вики-ссылки", "ссылка", "псевдоним", "скобки", "связать", "заметки"),
            codeExamples = listOf(
                PharosGuideCodeExample(
                    label = "Обычная ссылка",
                    code = "[[План проекта]]"
                ),
                PharosGuideCodeExample(
                    label = "Ссылка с другим текстом",
                    code = "[[План проекта|открыть дорожную карту]]"
                )
            )
        ),
        PharosGuideItem(
            id = "backlinks_and_graph",
            title = "Обратные ссылки, граф и цветные связи",
            body = "Откройте граф из верхней панели списка заметок, из настроек или прямо из редактора, чтобы увидеть все исходящие и обратные связи. " +
                "Переключайте режимы цвета связей: «Авто», «По тегу», «По блокноту» и «Направление» (входящие, исходящие, взаимные), а нажатием на легенду подсвечивайте нужные связи. " +
                "Для отдельной связи можно выбрать цветовой пресет («Обычный», «Контакт», «Проект», «Идея», «Задача», «Справка», «Важное») и короткую подпись. " +
                "Нажатие на любой узел сразу открывает соответствующую заметку.",
            keywords = listOf("обратные ссылки", "граф", "связи", "карта", "сеть", "цвет", "цветные", "режим", "пресет", "подпись", "тег", "блокнот", "направление")
        )
    )
)

private fun lockedNotesSectionEn() = PharosGuideSection(
    id = "locked_notes",
    title = "Locked notes",
    summary = "Per-note passphrase lock, keyboard privacy, and zero backdoors",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "how_lock_works",
            title = "Passphrase-protected notes",
            body = "You can lock an individual note with its own passphrase right from the editor. " +
                "Locked note content is kept encrypted on your device, hidden from search and tag lists, and excluded from unencrypted exports such as .zip archives.",
            keywords = listOf("lock", "locked", "passphrase", "password", "encrypt", "private", "secret")
        ),
        PharosGuideItem(
            id = "autocorrect_and_recovery",
            title = "Why autocorrect is disabled & no recovery",
            body = "Autocorrect and keyboard suggestions are turned off in passphrase fields so your keyboard does not remember, learn, or transmit your secret words. " +
                "There is no cloud account, no reset button, and no hidden backdoor.",
            keywords = listOf("autocorrect", "keyboard", "forgot", "recover", "reset", "backdoor", "lost password"),
            callout = PharosGuideCallout(
                title = "Forgotten passphrases cannot be recovered",
                body = "PharosNotes never stores your passphrase. If you forget the passphrase for a locked note or an encrypted .phvault backup, its contents cannot be unlocked or restored.",
                tone = PharosCalloutTone.CAUTION
            )
        )
    )
)

private fun lockedNotesSectionRu() = PharosGuideSection(
    id = "locked_notes",
    title = "Защита",
    summary = "Защищённые заметки: пароль, приватность клавиатуры и без лазеек",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "how_lock_works",
            title = "Защита заметки парольной фразой",
            body = "Любую заметку можно закрыть отдельной парольной фразой прямо в редакторе. " +
                "Её содержимое хранится на устройстве в зашифрованном виде, не попадает в поиск и список тегов и пропускается при обычном экспорте в .zip.",
            keywords = listOf("замок", "защита", "пароль", "парольная фраза", "шифрование", "приватно", "секрет")
        ),
        PharosGuideItem(
            id = "autocorrect_and_recovery",
            title = "Почему отключена автозамена и нет сброса",
            body = "В полях ввода парольной фразы автозамена и подсказки клавиатуры отключены, чтобы клавиатура не запоминала и не сохраняла ваш пароль. " +
                "В приложении нет облачного сброса, скрытого доступа и лазеек.",
            keywords = listOf("автозамена", "клавиатура", "забыл пароль", "восстановление", "сброс", "доступ"),
            callout = PharosGuideCallout(
                title = "Забытую парольную фразу нельзя восстановить",
                body = "PharosNotes не хранит ваши парольные фразы. Если вы потеряете пароль от заметки или архива .phvault, расшифровать их содержимое будет невозможно.",
                tone = PharosCalloutTone.CAUTION
            )
        )
    )
)

private fun attachmentsSectionEn() = PharosGuideSection(
    id = "attachments",
    title = "Attachments",
    summary = "Voice memos, sketches, and photos inline",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "voice_memos",
            title = "Voice memos with waveform playback",
            body = "Grant microphone access when prompted to record voice memos directly inside a note. " +
                "You can pause and resume recording before saving. Saved memos appear as inline waveform cards: " +
                "tap or drag along the bars to jump to any second, and switch playback speed between 1×, 1.5×, and 2×.",
            keywords = listOf("voice", "memo", "audio", "record", "pause", "resume", "play", "waveform", "scrub", "seek", "speed", "microphone")
        ),
        PharosGuideItem(
            id = "voice_legal_disclaimer",
            title = "Voice recording consent & local storage",
            body = "PharosNotes saves audio strictly locally inside your note with zero cloud transmission unless you explicitly enable encrypted sync. " +
                "Recording laws vary by country and region — notify participants and obtain consent whenever required.",
            keywords = listOf("voice", "legal", "consent", "law", "disclaimer", "privacy", "local", "risk"),
            callout = PharosGuideCallout(
                title = "Record responsibly at your own risk",
                body = "Recording conversations or other people's voices without consent may violate local laws. You are solely responsible for complying with applicable regulations.",
                tone = PharosCalloutTone.CAUTION
            )
        ),
        PharosGuideItem(
            id = "sketches_and_photos",
            title = "Sketches & photo previews",
            body = "Attach photos from your gallery or draw quick diagrams on the built-in sketch canvas. " +
                "Tap any sketch to open the full-screen preview with pinch-to-zoom, pan, double-tap reset, and removal controls.",
            keywords = listOf("sketch", "draw", "photo", "image", "picture", "preview", "zoom", "attachment")
        ),
        PharosGuideItem(
            id = "arca_viewer",
            title = "Safe file viewing with Arca",
            body = "By default, external file attachments open strictly in Arca — an isolated offline viewer built with Safe Rust and WebAssembly that asks for zero Android permissions. " +
                "Voice memos stay inline inside your note and never leave PharosNotes. " +
                "To install or update Arca, open Settings → Privacy & data → Arca attachment viewer and tap Install (opens PharosSuite).",
            keywords = listOf("arca", "viewer", "sandbox", "rust", "wasm", "attachment", "file", "photo", "install", "security", "permissions", "suite")
        )
    )
)

private fun attachmentsSectionRu() = PharosGuideSection(
    id = "attachments",
    title = "Вложения",
    summary = "Голосовые заметки с паузой, наброски и фото",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "voice_memos",
            title = "Голосовые заметки со шкалой волны",
            body = "Разрешите доступ к микрофону, чтобы записывать аудио прямо внутри заметки. " +
                "Запись можно ставить на паузу и продолжать перед сохранением. Готовые записи отображаются прямо в заметке: " +
                "нажимайте или перетаскивайте ползунок по волне для точной перемотки и переключайте скорость 1×, 1.5× или 2×.",
            keywords = listOf("голос", "аудио", "диктофон", "запись", "пауза", "продолжить", "волна", "перемотка", "скорость", "микрофон")
        ),
        PharosGuideItem(
            id = "voice_legal_disclaimer",
            title = "Согласие на запись и локальное хранение",
            body = "PharosNotes хранит аудио строго локально внутри заметки и никуда его не отправляет, если вы сами не включите зашифрованную синхронизацию. " +
                "Требования закона зависят от страны и региона — уведомляйте собеседников и получайте согласие, когда это требуется.",
            keywords = listOf("голос", "закон", "согласие", "предупреждение", "дисклеймер", "приватность", "локально", "риск"),
            callout = PharosGuideCallout(
                title = "Запись ведётся на ваш страх и риск",
                body = "Запись разговоров или голосов других людей без их согласия может нарушать местные законы. Ответственность за соблюдение правил лежит полностью на вас.",
                tone = PharosCalloutTone.CAUTION
            )
        ),
        PharosGuideItem(
            id = "sketches_and_photos",
            title = "Наброски и предпросмотр фотографий",
            body = "Прикрепляйте фотографии из галереи или рисуйте схемы на встроенном холсте. " +
                "Нажмите на набросок, чтобы открыть полноэкранный просмотр с масштабированием, сдвигом и сбросом двойным нажатием.",
            keywords = listOf("набросок", "рисунок", "фото", "изображение", "просмотр", "масштаб", "вложение")
        ),
        PharosGuideItem(
            id = "arca_viewer",
            title = "Безопасный просмотр вложений через Arca",
            body = "По умолчанию внешние файловые вложения открываются только через Arca — изолированный офлайн-просмотрщик на Safe Rust и WebAssembly без единого разрешения Android. " +
                "Голосовые заметки остаются прямо внутри заметки и воспроизводятся локально. " +
                "Чтобы установить или обновить Arca, перейдите в «Настройки» → «Приватность и данные» → «Просмотрщик вложений Arca» и нажмите «Установить» (откроется PharosSuite).",
            keywords = listOf("arca", "арка", "просмотрщик", "песочница", "rust", "wasm", "вложение", "файл", "фото", "установка", "безопасность", "разрешения", "suite")
        )
    )
)

private fun exportAndBackupSectionEn() = PharosGuideSection(
    id = "export_backup",
    title = "Export & backup",
    summary = "Compare encrypted .phvault archives, local folder sync, and plain exports",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "export_comparison",
            title = "Choosing the right format",
            body = "Use Settings → Privacy & data for encrypted backups, or export individual notes from the editor menu.",
            keywords = listOf("export", "backup", "phvault", "vault", "md", "markdown", "html", "pdf", "txt", "zip", "folder", "sync"),
            table = PharosGuideTable(
                headers = listOf("Option", "What's included", "Protection", "Best for"),
                rows = listOf(
                    listOf(
                        ".phvault backup",
                        "All notes, notebooks, and locked notes",
                        "Encrypted with your passphrase",
                        "Full private backups and moving to a new phone"
                    ),
                    listOf(
                        "Local folder sync",
                        "Encrypted backup copy in a folder you choose on this device",
                        "Encrypted with your passphrase",
                        "Keeping regular local backups without cloud accounts"
                    ),
                    listOf(
                        ".zip archive",
                        "Unlocked notes exported as readable files (locked notes skipped)",
                        "Unencrypted (plain files)",
                        "Portable archive for other editors"
                    ),
                    listOf(
                        ".md / .txt / .html / .pdf",
                        "Single note exported from the editor",
                        "Unencrypted (plain file)",
                        "Sharing, printing, or publishing one note"
                    )
                ),
                caption = "Scroll horizontally to see every column."
            ),
            callout = PharosGuideCallout(
                title = "Plain exports have no password",
                body = "Files saved as .md, .txt, .html, .pdf, or .zip can be read by anyone who can open them. " +
                    "Always prefer .phvault or local folder sync for private backups.",
                tone = PharosCalloutTone.INFO
            )
        )
    )
)

private fun exportAndBackupSectionRu() = PharosGuideSection(
    id = "export_backup",
    title = "Экспорт и копии",
    summary = "Резервные копии .phvault, локальная папка и обычные файлы",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "export_comparison",
            title = "Какой формат выбрать",
            body = "Создавайте зашифрованные копии в «Настройки» → «Приватность и данные», а отдельные заметки экспортируйте из меню редактора.",
            keywords = listOf("экспорт", "резервная копия", "phvault", "архив", "md", "markdown", "html", "pdf", "txt", "zip", "папка", "синхронизация"),
            table = PharosGuideTable(
                headers = listOf("Способ", "Что входит", "Защита", "Для чего подходит"),
                rows = listOf(
                    listOf(
                        "Архив .phvault",
                        "Все заметки, блокноты и защищённые записи",
                        "Шифруется вашей парольной фразой",
                        "Полные приватные копии и переезд на другое устройство"
                    ),
                    listOf(
                        "Локальная папка",
                        "Зашифрованная копия в выбранной папке на устройстве",
                        "Шифруется вашей парольной фразой",
                        "Регулярное резервирование без облачных аккаунтов"
                    ),
                    listOf(
                        "Архив .zip",
                        "Открытые заметки (защищённые пропускаются)",
                        "Без шифрования (обычные файлы)",
                        "Перенос в другие текстовые редакторы"
                    ),
                    listOf(
                        ".md / .txt / .html / .pdf",
                        "Одна заметка из меню редактора",
                        "Без шифрования (обычный файл)",
                        "Отправка, печать или публикация одной заметки"
                    )
                ),
                caption = "Прокрутите таблицу в сторону, чтобы увидеть все столбцы."
            ),
            callout = PharosGuideCallout(
                title = "Обычный экспорт не защищён паролем",
                body = "Файлы .md, .txt, .html, .pdf и .zip сможет прочитать любой, у кого есть к ним доступ. " +
                    "Для личных резервных копий используйте .phvault или локальную папку.",
                tone = PharosCalloutTone.INFO
            )
        )
    )
)

private fun privacyAndEditionsSectionEn() = PharosGuideSection(
    id = "privacy_editions",
    title = "Privacy",
    summary = "Offline vs standard edition, zero telemetry, and Network log",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "editions",
            title = "Offline edition vs Standard edition",
            body = "The offline edition removes network access completely and turns off release checks and cloud sync. " +
                "Encrypted .phvault backups, local folder sync, Markdown editing, attachments, and the graph work in both editions.",
            keywords = listOf("offline", "standard", "edition", "network", "internet", "updates")
        ),
        PharosGuideItem(
            id = "zero_telemetry",
            title = "Zero telemetry & Network log",
            body = "PharosNotes has no analytics, no ad SDKs, no crash trackers, and no background data collection. " +
                "Open Settings → Privacy & data → Network log to review outbound requests (such as optional release checks in the standard edition). " +
                "Log entries never contain passphrases, keys, or note text.",
            keywords = listOf("privacy", "telemetry", "analytics", "ads", "tracking", "network", "log", "audit")
        )
    )
)

private fun privacyAndEditionsSectionRu() = PharosGuideSection(
    id = "privacy_editions",
    title = "Приватность",
    summary = "Офлайн- и стандартная версии, отсутствие телеметрии и журнал сети",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "editions",
            title = "Офлайн-версия и стандартная версия",
            body = "Офлайн-версия полностью лишена доступа к сети и отключает проверку обновлений и облачную синхронизацию. " +
                "Архивы .phvault, локальная папка, редактор Markdown, вложения и граф связей работают в обеих версиях.",
            keywords = listOf("офлайн", "стандартная", "версия", "сеть", "интернет", "обновления")
        ),
        PharosGuideItem(
            id = "zero_telemetry",
            title = "Без телеметрии и с журналом сети",
            body = "В PharosNotes нет аналитики, рекламных модулей, трекеров и скрытого сбора данных. " +
                "В «Настройки» → «Приватность и данные» → «Журнал сети» можно проверить исходящие запросы " +
                "(например, проверку релизов в стандартной версии). Пароли, ключи и текст заметок в журнал не попадают.",
            keywords = listOf("приватность", "телеметрия", "аналитика", "реклама", "трекеры", "журнал", "сеть")
        )
    )
)
