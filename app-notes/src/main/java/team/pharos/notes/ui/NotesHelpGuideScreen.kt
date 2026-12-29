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

internal const val HELP_TECHNICAL_DETAILS_SECTION_ID = "technical_details"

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
        if (isRu) buildRussianNotesGuideSections() else buildEnglishNotesGuideSections()
    }

    PharosHelpGuideScreen(
        title = if (isRu) "Справка и руководство" else "Help & guide",
        subtitle = "PharosNotes",
        sections = sections,
        onBack = onBack,
        modifier = modifier
    )
}

internal fun buildEnglishNotesGuideSections(): List<PharosGuideSection> = listOf(
    gettingStartedSectionEn(),
    remindersAndWidgetsSectionEn(),
    formattingAndEditorSectionEn(),
    attachmentsSectionEn(),
    linksAndGraphSectionEn(),
    lockedNotesSectionEn(),
    exportAndBackupSectionEn(),
    privacyAndEditionsSectionEn(),
    technicalDetailsSectionEn()
)

internal fun buildRussianNotesGuideSections(): List<PharosGuideSection> = listOf(
    gettingStartedSectionRu(),
    remindersAndWidgetsSectionRu(),
    formattingAndEditorSectionRu(),
    attachmentsSectionRu(),
    linksAndGraphSectionRu(),
    lockedNotesSectionRu(),
    exportAndBackupSectionRu(),
    privacyAndEditionsSectionRu(),
    technicalDetailsSectionRu()
)

private fun gettingStartedSectionEn() = PharosGuideSection(
    id = "getting_started",
    title = "Getting started",
    summary = "Quick-create menu, interactive card checklists, automatic saving, notebooks, and tags",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "quick_create_and_checklists",
            title = "Quick-create menu & interactive checklists",
            body = "Tap + on the Notes screen to open the quick-create menu and pick Note for a blank page, " +
                "Checklist to start a task list right away, or Voice note to record audio immediately. " +
                "For checklist notes, you can tick items off directly on cards in your list or grid without opening the editor. " +
                "Ready-made templates for meetings, journals, and plans are also available from the top bar.",
            keywords = listOf("new note", "quick create", "checklist", "tasks", "card", "voice note", "template", "meeting", "journal")
        ),
        PharosGuideItem(
            id = "autosave_and_trash",
            title = "Automatic saving & 30-day Trash",
            body = "Changes save automatically as you write and whenever you close the editor or leave the app, " +
                "so switching apps or locking your phone never loses your work. " +
                "Previous versions are kept in Revision history, and notes moved to Trash stay recoverable for 30 days.",
            keywords = listOf("save", "autosave", "leave app", "background", "trash", "restore", "delete", "30 days", "history", "revision")
        ),
        PharosGuideItem(
            id = "organization",
            title = "Notebooks, colors, tags, pinning & archive",
            body = "Organize notes into notebooks on the Notebooks tab, give individual notes a soft pastel tint, " +
                "and add tags like #work or #ideas for fast filtering. " +
                "Pin important notes to the top, switch between list and 2-column grid views, " +
                "and move finished notes to the Archive tab to keep your main list calm.",
            keywords = listOf("notes", "notebooks", "color", "pastel", "tags", "pin", "pinned", "archive", "filter", "sort", "grid", "list")
        ),
        PharosGuideItem(
            id = "manual_order_and_reordering",
            title = "Manual card order & checklist reordering",
            body = "Open the sort menu next to the search bar and choose Manual order to arrange notes in your own sequence. " +
                "Drag the handle on any card or tap the up and down arrows to move notes inside the pinned or main sections. " +
                "Inside the editor, notes with two or more checklist items show a Reorder items panel where you can drag or nudge tasks without disturbing surrounding text.",
            keywords = listOf("manual", "order", "drag", "drop", "reorder", "arrange", "cards", "checklist", "tasks", "arrows")
        )
    )
)

private fun gettingStartedSectionRu() = PharosGuideSection(
    id = "getting_started",
    title = "Начало работы",
    summary = "Меню быстрого создания, списки дел на карточках, автосохранение, блокноты и свой порядок",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "quick_create_and_checklists",
            title = "Быстрое создание и списки дел на карточках",
            body = "Нажмите + на экране заметок, чтобы открыть меню быстрого создания и выбрать «Заметка» для пустой записи, " +
                "«Список дел» для задач или «Голосовая» для мгновенной записи голоса. " +
                "В списках дел пункты можно отмечать прямо на карточках в ленте или сетке, не открывая редактор. " +
                "В верхней панели также доступны готовые шаблоны для встреч, дневника и планов.",
            keywords = listOf("новая заметка", "быстрое создание", "список дел", "чек-лист", "карточка", "голосовая", "шаблон", "встреча", "дневник")
        ),
        PharosGuideItem(
            id = "autosave_and_trash",
            title = "Автосохранение и корзина на 30 дней",
            body = "Заметки сохраняются автоматически во время набора, а также при закрытии редактора или выходе из приложения — " +
                "при переключении между программами и блокировке экрана текст не потеряется. " +
                "Прежние версии хранятся в истории изменений, а удалённые заметки можно восстановить из корзины в течение 30 дней.",
            keywords = listOf("сохранение", "автосохранение", "выход", "корзина", "восстановить", "удалить", "30 дней", "история", "версии")
        ),
        PharosGuideItem(
            id = "organization",
            title = "Блокноты, цвета, теги, закрепление и архив",
            body = "Раскладывайте записи по блокнотам на вкладке «Блокноты», выбирайте для карточек спокойный пастельный цвет " +
                "и добавляйте теги вроде #работа или #идеи для быстрого отбора. " +
                "Закрепляйте важное вверху, переключайтесь между списком и сеткой в две колонки " +
                "и убирайте завершённые заметки на вкладку «Архив».",
            keywords = listOf("заметки", "блокноты", "цвет", "пастель", "теги", "закрепить", "архив", "фильтр", "сортировка", "сетка", "список")
        ),
        PharosGuideItem(
            id = "manual_order_and_reordering",
            title = "Свой порядок карточек и перестановка задач",
            body = "Откройте меню сортировки рядом со строкой поиска и выберите «Свой порядок», чтобы расставить заметки вручную. " +
                "Потяните за маркер на карточке или нажимайте стрелки вверх и вниз, чтобы перемещать записи среди закреплённых или обычных заметок. " +
                "В редакторе для заметок с двумя и более пунктами списка появляется блок «Порядок пунктов» для перетаскивания задач без сбоя остального текста.",
            keywords = listOf("свой порядок", "перетаскивание", "порядок", "карточки", "чек-лист", "задачи", "перестановка", "стрелки")
        )
    )
)

private fun remindersAndWidgetsSectionEn() = PharosGuideSection(
    id = "reminders_widgets",
    title = "Reminders & home-screen widgets",
    summary = "Built-in local reminders, 15-minute snooze, sticky note widget, and pinned notes widget",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "note_reminders",
            title = "Built-in note reminders",
            body = "Tap Reminder in the editor metadata bar or top-right menu to schedule a local alert for any note. " +
                "Pick quick presets (in 1 hour, this evening at 19:00, or tomorrow at 09:00) or choose any custom date and time. " +
                "When a reminder fires, you can open the note directly from the notification or snooze it for 15 minutes. " +
                "For password-protected notes, notifications show only a generic reminder label so private titles never appear on the lock screen.",
            keywords = listOf("reminder", "reminders", "alarm", "notification", "snooze", "schedule", "time", "date", "locked")
        ),
        PharosGuideItem(
            id = "home_screen_widgets",
            title = "Sticky note & Pinned notes widgets",
            body = "Add PharosNotes widgets from your Android home screen picker. " +
                "Sticky note pins a single chosen note (or your latest pinned note) with its subtle pastel tint for instant reading. " +
                "Pinned notes shows up to four pinned or recent notes alongside + Note and + Checklist buttons to start writing in one tap. " +
                "Password-protected notes are always masked on widgets so encrypted content never leaks onto the home screen.",
            keywords = listOf("widget", "widgets", "home screen", "sticky note", "pinned notes", "quick create", "checklist", "privacy", "locked")
        )
    )
)

private fun remindersAndWidgetsSectionRu() = PharosGuideSection(
    id = "reminders_widgets",
    title = "Напоминания и виджеты",
    summary = "Встроенные локальные напоминания, перенос на 15 минут, стикер и список закреплённых на главном экране",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "note_reminders",
            title = "Встроенные напоминания о заметках",
            body = "Нажмите «Напоминание» в строке свойств или в меню редактора, чтобы задать локальное уведомление для заметки. " +
                "Доступны быстрые варианты (через 1 час, сегодня в 19:00, завтра в 09:00) или произвольные дата и время. " +
                "Из уведомления можно сразу открыть заметку или отложить напоминание на 15 минут. " +
                "Для заметок с паролем показывается нейтральный заголовок, чтобы личные названия не попадали на экран блокировки.",
            keywords = listOf("напоминание", "напоминания", "уведомление", "отложить", "время", "дата", "расписание", "пароль")
        ),
        PharosGuideItem(
            id = "home_screen_widgets",
            title = "Виджеты «Заметка-стикер» и «Закреплённые заметки»",
            body = "Добавьте виджеты PharosNotes через меню виджетов на главном экране Android. " +
                "«Заметка-стикер» держит перед глазами одну выбранную или последнюю закреплённую заметку с её мягким фоновым оттенком. " +
                "«Закреплённые заметки» показывают до четырёх важных или недавних записей и кнопки «+ Заметка» и «+ Список» для быстрого создания. " +
                "Заметки с паролем на виджетах всегда скрыты, чтобы защищённый текст не отображался на рабочем столе.",
            keywords = listOf("виджет", "виджеты", "главный экран", "стикер", "закреплённые", "быстрое создание", "список", "приватность", "пароль")
        )
    )
)

private fun formattingAndEditorSectionEn() = PharosGuideSection(
    id = "formatting_editor",
    title = "Writing & formatting",
    summary = "Fixed 7-button toolbar, Formatting (Aa) menu, undo/redo, and Preview mode",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "formatting_bar",
            title = "Fixed 7-button bar & Formatting (Aa) menu",
            body = "Above the keyboard sits a fixed 7-button bar with your everyday tools: " +
                "Checklist, Bold, Italic, Bullet list, Photo, Voice memo, and the Aa button. " +
                "Tap Aa to open the Formatting menu for headings (H1–H3), strikethrough, numbered lists, quotes, " +
                "callouts, dividers, links to other notes, tables, sketches, and inline code.",
            keywords = listOf(
                "toolbar", "formatting", "aa", "bold", "italic", "heading", "checklist",
                "bullet", "numbered", "quote", "callout", "table", "sketch", "divider"
            )
        ),
        PharosGuideItem(
            id = "preview_and_undo",
            title = "Edit, Preview, Undo & Revision history",
            body = "Switch between Edit and Preview in the top bar to read your formatted note cleanly and tap checkboxes or links. " +
                "Undo and Redo step cleanly through recent edits, and Revision history in the top-right menu lets you review or restore earlier snapshots.",
            keywords = listOf("edit", "preview", "undo", "redo", "history", "revision", "restore")
        ),
        PharosGuideItem(
            id = "appearance_styling",
            title = "Paper backgrounds, fonts & badges",
            body = "Open Appearance from the editor metadata bar or top-right menu to customize a note's look. " +
                "Combine a soft color tint with subtle paper styles (Plain, Lined, Grid, Dots, Warm paper, or Slate paper), " +
                "choose a readable font preset (Default, Serif, Monospace, or Rounded), and attach a clean vector badge " +
                "(such as Bookmark, Idea, Work, Home, Study, or Shopping) that also appears on unlocked note cards.",
            keywords = listOf("appearance", "paper", "lined", "grid", "dots", "warm paper", "slate", "font", "serif", "mono", "rounded", "badge", "icon", "style")
        )
    )
)

private fun formattingAndEditorSectionRu() = PharosGuideSection(
    id = "formatting_editor",
    title = "Редактор и оформление",
    summary = "Панель из 7 кнопок, меню «Форматирование» (Aa), бумага, шрифты, значки и просмотр",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "formatting_bar",
            title = "Панель из 7 кнопок и меню «Форматирование» (Aa)",
            body = "Над клавиатурой закреплена панель из 7 главных кнопок: " +
                "чек-лист, жирный, курсив, маркированный список, фото, голосовая заметка и кнопка Aa. " +
                "Нажмите Aa, чтобы открыть меню «Форматирование» с заголовками (H1–H3), зачёркиванием, " +
                "нумерованным списком, цитатами, выносками, разделителем, ссылкой на заметку, таблицей и наброском.",
            keywords = listOf(
                "панель", "форматирование", "aa", "жирный", "курсив", "заголовок", "чек-лист",
                "список", "цитата", "выноска", "таблица", "набросок", "разделитель"
            )
        ),
        PharosGuideItem(
            id = "preview_and_undo",
            title = "Правка, просмотр, отмена и история изменений",
            body = "Переключайтесь между режимами «Правка» и «Просмотр» в верхней панели, чтобы читать оформленный текст и отмечать задачи. " +
                "Кнопки отмены и повтора возвращают недавние правки, а «История изменений» в меню справа позволяет восстановить прошлую версию.",
            keywords = listOf("правка", "просмотр", "отменить", "повторить", "история", "версия", "восстановить")
        ),
        PharosGuideItem(
            id = "appearance_styling",
            title = "Бумага, шрифты и значки заметок",
            body = "Откройте «Оформление» в строке свойств или в меню редактора, чтобы настроить внешний вид записи. " +
                "Сочетайте мягкий цвет заметки со спокойным фоном листа (обычный, линейка, клетка, точки, тёплая или графитовая бумага), " +
                "выбирайте шрифт (обычный, с засечками, моноширинный или округлый) и добавляйте аккуратный векторный значок " +
                "(например, «Работа», «Идея», «Дом», «Учёба» или «Покупки»), который отображается в редакторе и на открытых карточках.",
            keywords = listOf("оформление", "бумага", "линейка", "клетка", "точки", "шрифт", "засечки", "моноширинный", "значок", "стиль")
        )
    )
)

private fun attachmentsSectionEn() = PharosGuideSection(
    id = "attachments",
    title = "Voice memos & attachments",
    summary = "Voice recording with pause and waveform playback, sketches, photos, and safe viewing in Arca",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "voice_memos",
            title = "Voice memos with pause & waveform playback",
            body = "Start a voice memo from the quick-create menu (Voice note) or tap the microphone button in the editor toolbar. " +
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
            title = "Photos & sketches",
            body = "Attach photos from your gallery or draw quick diagrams on the built-in sketch canvas. " +
                "Tap any sketch to open the full-screen preview with pinch-to-zoom, pan, double-tap reset, and removal controls.",
            keywords = listOf("sketch", "draw", "photo", "image", "picture", "preview", "zoom", "attachment")
        ),
        PharosGuideItem(
            id = "offline_text_from_photo",
            title = "100% offline text from photo",
            body = "Choose Text from photo in the editor menu (or the Notes list menu to create a new note directly) to extract text from an image locally on your phone. " +
                "Recognition runs 100% offline with zero cloud services, zero third-party SDKs, and zero telemetry, working best with crisp printed text and screenshots. " +
                "You can review and edit the recognized text before inserting it into your note, and Undo removes the insertion in one tap.",
            keywords = listOf("ocr", "text from photo", "scan", "screenshot", "printed text", "offline", "image", "extract", "arca"),
            callout = PharosGuideCallout(
                title = "Arca privacy confirmation",
                body = "When Open file attachments only in Arca is enabled, PharosNotes asks for your explicit confirmation before decoding a selected image locally for text recognition.",
                tone = PharosCalloutTone.INFO
            )
        ),
        PharosGuideItem(
            id = "arca_viewer",
            title = "Safe file viewing with Arca",
            body = "By default, PharosNotes opens attachments only in Arca, an isolated viewer with no permissions or network access. " +
                "Voice memos stay inline inside your note and never leave PharosNotes. " +
                "Before opening a file, PharosNotes also checks Arca's official signature. " +
                "Install or update Arca under Settings → Privacy & backup → Arca attachment viewer.",
            keywords = listOf("arca", "viewer", "isolated", "attachment", "file", "photo", "install", "security", "permissions", "suite")
        )
    )
)

private fun attachmentsSectionRu() = PharosGuideSection(
    id = "attachments",
    title = "Голос, фото и вложения",
    summary = "Голосовые заметки с паузой, наброски, текст с фото офлайн и безопасный просмотр в Arca",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "voice_memos",
            title = "Голосовые заметки с паузой и шкалой волны",
            body = "Создайте аудиозапись из меню быстрого создания («Голосовая») или нажмите кнопку микрофона на панели редактора. " +
                "Запись можно ставить на паузу и продолжать перед сохранением. Готовые записи отображаются прямо в заметке: " +
                "нажимайте или ведите по шкале волны для точной перемотки и переключайте скорость 1×, 1.5× или 2×.",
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
            title = "Фотографии и наброски",
            body = "Прикрепляйте фотографии из галереи или рисуйте схемы на встроенном холсте. " +
                "Нажмите на набросок, чтобы открыть полноэкранный просмотр с масштабированием, сдвигом и сбросом двойным нажатием.",
            keywords = listOf("набросок", "рисунок", "фото", "изображение", "просмотр", "масштаб", "вложение")
        ),
        PharosGuideItem(
            id = "offline_text_from_photo",
            title = "Текст с фото полностью офлайн",
            body = "Выберите «Текст с фото» в меню редактора (или в меню списка заметок, чтобы сразу создать новую запись), чтобы извлечь текст с изображения прямо на устройстве. " +
                "Распознавание работает на 100% офлайн без облака, внешних сервисов и телеметрии — лучше всего оно справляется с чётким печатным текстом и скриншотами. " +
                "Перед вставкой текст можно проверить и поправить, а кнопка отмены убирает вставку одним нажатием.",
            keywords = listOf("текст с фото", "распознавание", "скан", "скриншот", "печатный текст", "офлайн", "фото", "arca"),
            callout = PharosGuideCallout(
                title = "Подтверждение приватности Arca",
                body = "Когда включён режим «Открывать файловые вложения только через Arca», PharosNotes запрашивает ваше явное подтверждение перед локальной обработкой выбранного изображения.",
                tone = PharosCalloutTone.INFO
            )
        ),
        PharosGuideItem(
            id = "arca_viewer",
            title = "Безопасный просмотр вложений через Arca",
            body = "По умолчанию PharosNotes открывает вложения только через Arca — изолированный просмотрщик без разрешений и доступа к сети. " +
                "Голосовые заметки остаются внутри заметки и воспроизводятся локально. " +
                "Перед открытием файла проверяется официальная подпись Arca. " +
                "Установить или обновить Arca можно в разделе «Настройки» → «Приватность и резервные копии» → «Просмотрщик вложений Arca».",
            keywords = listOf("arca", "арка", "просмотрщик", "изоляция", "вложение", "файл", "фото", "установка", "безопасность", "разрешения", "suite")
        )
    )
)

private fun linksAndGraphSectionEn() = PharosGuideSection(
    id = "links_graph",
    title = "Links & graph",
    summary = "Links between notes, backlinks, colored connections, and relation labels",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "note_links",
            title = "Connecting related notes",
            body = "Link to another note by choosing Link to note in the Formatting (Aa) menu and picking a title from your library. " +
                "Tapping a link opens the linked note directly, or creates a new note if that title does not exist yet.",
            keywords = listOf("link", "links", "connect", "notes", "reference")
        ),
        PharosGuideItem(
            id = "backlinks_and_graph",
            title = "Backlinks & knowledge graph",
            body = "Open the graph from the Notes top bar, from Settings, or from any note's menu to see every outgoing link and incoming backlink. " +
                "Switch connection colors between Auto, By Tag, By Notebook, and Direction, and tap any node to jump straight to that note.",
            keywords = listOf("backlink", "backlinks", "graph", "connections", "map", "links", "color", "tag", "notebook", "direction")
        )
    )
)

private fun linksAndGraphSectionRu() = PharosGuideSection(
    id = "links_graph",
    title = "Связи и граф",
    summary = "Ссылки между заметками, обратные ссылки, цветные связи и подписи отношений",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "note_links",
            title = "Ссылки на другие заметки",
            body = "Чтобы связать две записи, выберите «Ссылка на заметку» в меню «Форматирование» (Aa) и укажите нужный заголовок. " +
                "Нажатие на ссылку сразу открывает связанную заметку или создаёт новую, если такой ещё нет.",
            keywords = listOf("ссылка", "ссылки", "связать", "заметки", "переход")
        ),
        PharosGuideItem(
            id = "backlinks_and_graph",
            title = "Обратные ссылки и граф знаний",
            body = "Откройте граф из верхней панели списка заметок, из настроек или прямо из меню редактора, чтобы увидеть входящие и исходящие связи. " +
                "Переключайте окраску связей («Авто», «По тегу», «По блокноту», «Направление») и нажимайте на любой узел для быстрого перехода.",
            keywords = listOf("обратные ссылки", "граф", "связи", "карта", "цвет", "тег", "блокнот", "направление")
        )
    )
)

private fun lockedNotesSectionEn() = PharosGuideSection(
    id = "locked_notes",
    title = "Password-protected notes",
    summary = "Per-note password protection, keyboard privacy, and zero backdoors",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "how_lock_works",
            title = "Protecting a note with a password",
            body = "Tap the lock icon in the editor top bar to protect any note with its own password. " +
                "Protected notes stay encrypted on your device, appear under the Locked filter, stay hidden from search and tags, " +
                "and are skipped during plain unencrypted exports such as .zip archives.",
            keywords = listOf("lock", "locked", "password", "passphrase", "encrypt", "private", "secret")
        ),
        PharosGuideItem(
            id = "autocorrect_and_recovery",
            title = "Keyboard privacy & no password recovery",
            body = "Autocorrect and keyboard suggestions are turned off in password fields so your keyboard does not memorize or share your secret words. " +
                "There is no cloud account, no reset button, and no hidden backdoor.",
            keywords = listOf("autocorrect", "keyboard", "forgot", "recover", "reset", "backdoor", "lost password"),
            callout = PharosGuideCallout(
                title = "Forgotten passwords cannot be recovered",
                body = "PharosNotes never stores your password. If you forget the password for a protected note or an encrypted .phvault backup, its contents cannot be unlocked or restored.",
                tone = PharosCalloutTone.CAUTION
            )
        )
    )
)

private fun lockedNotesSectionRu() = PharosGuideSection(
    id = "locked_notes",
    title = "Заметки с паролем",
    summary = "Защита отдельных заметок паролем, приватность клавиатуры и отсутствие лазеек",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "how_lock_works",
            title = "Защита заметки паролем",
            body = "Нажмите значок замка в верхней панели редактора, чтобы защитить любую заметку отдельным паролем. " +
                "Её содержимое хранится на устройстве в зашифрованном виде, отображается в фильтре «С паролем», " +
                "не попадает в поиск и список тегов и пропускается при обычном экспорте в .zip.",
            keywords = listOf("замок", "защита", "пароль", "с паролем", "шифрование", "приватно", "секрет")
        ),
        PharosGuideItem(
            id = "autocorrect_and_recovery",
            title = "Приватность клавиатуры и отсутствие сброса",
            body = "В полях ввода пароля автозамена и подсказки клавиатуры отключены, чтобы клавиатура не запоминала введённые слова. " +
                "В приложении нет облачного сброса, скрытого доступа и лазеек.",
            keywords = listOf("автозамена", "клавиатура", "забыл пароль", "восстановление", "сброс", "доступ"),
            callout = PharosGuideCallout(
                title = "Забытый пароль нельзя восстановить",
                body = "PharosNotes не хранит ваши пароли. Если вы потеряете пароль от защищённой заметки или архива .phvault, расшифровать их содержимое будет невозможно.",
                tone = PharosCalloutTone.CAUTION
            )
        )
    )
)

private fun exportAndBackupSectionEn() = PharosGuideSection(
    id = "export_backup",
    title = "Export & backup",
    summary = "Compare encrypted .phvault backups, local folder sync, and plain file exports",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "export_comparison",
            title = "Choosing the right format",
            body = "Use Settings → Privacy & backup for encrypted backups, or export individual notes from the editor menu.",
            keywords = listOf("export", "backup", "phvault", "vault", "html", "pdf", "txt", "zip", "folder", "sync"),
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
    summary = "Резервные копии .phvault, локальная папка и экспорт в обычные файлы",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "export_comparison",
            title = "Какой формат выбрать",
            body = "Создавайте зашифрованные копии в «Настройки» → «Приватность и резервные копии», а отдельные заметки экспортируйте из меню редактора.",
            keywords = listOf("экспорт", "резервная копия", "phvault", "архив", "html", "pdf", "txt", "zip", "папка", "синхронизация"),
            table = PharosGuideTable(
                headers = listOf("Способ", "Что входит", "Защита", "Для чего подходит"),
                rows = listOf(
                    listOf(
                        "Архив .phvault",
                        "Все заметки, блокноты и записи с паролем",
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
                        "Открытые заметки (записи с паролем пропускаются)",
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
    title = "Privacy & editions",
    summary = "Offline vs Standard edition, zero telemetry, and Network audit log",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "editions",
            title = "Offline edition vs Standard edition",
            body = "The offline edition removes network access completely and turns off release checks and cloud sync. " +
                "Encrypted .phvault backups, local folder sync, reminders, home-screen widgets, styling, offline text from photo, voice memos, attachments, and the graph work in both editions.",
            keywords = listOf("offline", "standard", "edition", "network", "internet", "updates")
        ),
        PharosGuideItem(
            id = "zero_telemetry",
            title = "Zero telemetry & Network audit log",
            body = "PharosNotes has no analytics, no ad SDKs, no crash trackers, and no background data collection. " +
                "Open Settings → Privacy & backup → Network audit log to review outbound requests (such as optional release checks in the standard edition). " +
                "Log entries never contain passwords, keys, or note text.",
            keywords = listOf("privacy", "telemetry", "analytics", "ads", "tracking", "network", "log", "audit")
        )
    )
)

private fun privacyAndEditionsSectionRu() = PharosGuideSection(
    id = "privacy_editions",
    title = "Приватность и версии",
    summary = "Офлайн- и стандартная версии, отсутствие телеметрии и журнал сети",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "editions",
            title = "Офлайн-версия и стандартная версия",
            body = "Офлайн-версия полностью лишена доступа к сети и отключает проверку обновлений и облачную синхронизацию. " +
                "Архивы .phvault, локальная папка, напоминания, виджеты, оформление, текст с фото офлайн, голосовые заметки, вложения и граф связей работают в обеих версиях.",
            keywords = listOf("офлайн", "стандартная", "версия", "сеть", "интернет", "обновления")
        ),
        PharosGuideItem(
            id = "zero_telemetry",
            title = "Без телеметрии и с журналом сети",
            body = "В PharosNotes нет аналитики, рекламных модулей, трекеров и скрытого сбора данных. " +
                "В «Настройки» → «Приватность и резервные копии» → «Журнал сети» можно проверить исходящие запросы " +
                "(например, проверку релизов в стандартной версии). Пароли, ключи и текст заметок в журнал не попадают.",
            keywords = listOf("приватность", "телеметрия", "аналитика", "реклама", "трекеры", "журнал", "сеть")
        )
    )
)

private fun technicalDetailsSectionEn() = PharosGuideSection(
    id = HELP_TECHNICAL_DETAILS_SECTION_ID,
    title = "Technical details",
    summary = "Optional Markdown syntax, wikilinks, PHAR02 / AEAD / PBKDF2 encryption, and Arca Wasm sandbox",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "tech_markdown_syntax",
            title = "Markdown syntax & wikilinks",
            body = "Notes are stored as plain Markdown so your files remain portable across editors. " +
                "You can type Markdown directly or insert elements from the Formatting (Aa) menu, and open the full Markdown cheat sheet from the editor menu. " +
                "Internal wikilinks use [[Note title]] or [[Note title|Custom label]].",
            keywords = listOf("markdown", "syntax", "wikilink", "wikilinks", "h1", "h6", "code", "callout", "table"),
            table = PharosGuideTable(
                headers = listOf("Element", "Syntax", "Result"),
                rows = listOf(
                    listOf("Headings (H1–H6)", "# Title … ###### Small", "Section headings from level 1 to 6"),
                    listOf("Emphasis", "**bold**, *italic*, ~~strike~~", "Strong, slanted, or crossed-out text"),
                    listOf("Checklist", "- [ ] Task / - [x] Done", "Interactive checkboxes"),
                    listOf("Inline & block code", "`code` / ```lang ... ```", "Monospace snippet or fenced block"),
                    listOf("Callouts", "> [!NOTE], [!TIP], [!WARNING]", "Highlighted callout box"),
                    listOf("Wikilinks", "[[Title]] / [[Title|Alias]]", "Internal link between notes"),
                    listOf("Tables & divider", "| Col | Val | / ---", "Structured table or horizontal rule")
                ),
                caption = "Scroll horizontally to see every column."
            ),
            codeExamples = listOf(
                PharosGuideCodeExample(
                    label = "Checklist & callout",
                    code = "- [x] Plan outline\n- [ ] Write draft\n\n> [!NOTE] Context\n> Helpful background detail."
                ),
                PharosGuideCodeExample(
                    label = "Wikilink & table",
                    code = "See [[Project plan|roadmap]].\n\n| Column | Value |\n| :--- | ---: |\n| Notes | 12 |"
                )
            )
        ),
        PharosGuideItem(
            id = "tech_crypto_format",
            title = "PHAR02 encryption, AEAD & PBKDF2",
            body = "Locked notes and .phvault archives use the authenticated PHAR02 container format encrypted with AES-256-GCM (AEAD). " +
                "Keys are derived from your passphrase with PBKDF2-HMAC-SHA256 (600,000 iterations by default) with header fields bound as associated data. " +
                "Temporary passphrase and plaintext buffers are zeroized in memory immediately after encryption or decryption.",
            keywords = listOf("phar02", "aead", "aes-256-gcm", "pbkdf2", "hmac", "sha256", "kdf", "cryptography", "spec")
        ),
        PharosGuideItem(
            id = "tech_arca_and_manifest",
            title = "Arca Wasm sandbox, manifest flags & offline build",
            body = "External file attachments handed to Arca (org.arca.viewer) are parsed with Safe Rust inside a zero-import WebAssembly (Wasm) sandbox with zero Android permissions. " +
                "PharosNotes verifies Arca's official release signing certificate digest before sharing temporary FileProvider URIs. " +
                "Android Auto Backup is disabled (android:allowBackup=\"false\"), and the Offline flavor strips INTERNET and ACCESS_NETWORK_STATE in its manifest.",
            keywords = listOf("arca", "org.arca.viewer", "safe rust", "wasm", "webassembly", "sandbox", "certificate", "allowBackup", "manifest")
        )
    )
)

private fun technicalDetailsSectionRu() = PharosGuideSection(
    id = HELP_TECHNICAL_DETAILS_SECTION_ID,
    title = "Технические подробности",
    summary = "Синтаксис Markdown, вики-ссылки, шифрование PHAR02 / AEAD / PBKDF2 и песочница Arca (Wasm)",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "tech_markdown_syntax",
            title = "Синтаксис Markdown и вики-ссылки",
            body = "Заметки хранятся в обычном Markdown, чтобы их можно было переносить в любые редакторы. " +
                "Разметку можно писать вручную или вставлять через меню «Форматирование» (Aa), а подробная шпаргалка доступна из меню редактора. " +
                "Внутренние вики-ссылки записываются как [[Название]] или [[Название|текст ссылки]].",
            keywords = listOf("markdown", "синтаксис", "вики-ссылка", "вики-ссылки", "h1", "h6", "код", "выноска", "таблица"),
            table = PharosGuideTable(
                headers = listOf("Элемент", "Синтаксис", "Результат"),
                rows = listOf(
                    listOf("Заголовки (H1–H6)", "# Заголовок … ###### Мелкий", "Уровни заголовков от 1 до 6"),
                    listOf("Выделение", "**жирный**, *курсив*, ~~зачёркнутый~~", "Оформление текста в строке"),
                    listOf("Список задач", "- [ ] Дело / - [x] Готово", "Интерактивные флажки"),
                    listOf("Код и блоки кода", "`код` / ```lang ... ```", "Моноширинный фрагмент или блок"),
                    listOf("Выноски", "> [!NOTE], [!TIP], [!WARNING]", "Выделенный блок примечания"),
                    listOf("Вики-ссылки", "[[Название]] / [[Название|текст]]", "Внутренняя ссылка между заметками"),
                    listOf("Таблицы и линия", "| Кол | Знач | / ---", "Таблица или горизонтальный разделитель")
                ),
                caption = "Прокрутите таблицу в сторону, чтобы увидеть все столбцы."
            ),
            codeExamples = listOf(
                PharosGuideCodeExample(
                    label = "Список задач и выноска",
                    code = "- [x] Составить план\n- [ ] Написать черновик\n\n> [!NOTE] Пояснение\n> Полезная деталь к теме."
                ),
                PharosGuideCodeExample(
                    label = "Вики-ссылка и таблица",
                    code = "См. [[План проекта|дорожную карту]].\n\n| Колонка | Значение |\n| :--- | ---: |\n| Заметки | 12 |"
                )
            )
        ),
        PharosGuideItem(
            id = "tech_crypto_format",
            title = "Шифрование PHAR02, AEAD и PBKDF2",
            body = "Защищённые заметки и архивы .phvault используют аутентифицированный контейнер PHAR02 с шифрованием AES-256-GCM (AEAD). " +
                "Ключи выводятся из парольной фразы алгоритмом PBKDF2-HMAC-SHA256 (по умолчанию 600 000 итераций), а заголовок привязывается как аутентифицированные данные. " +
                "Временные буферы пароля и открытого текста затираются в памяти сразу после операции.",
            keywords = listOf("phar02", "aead", "aes-256-gcm", "pbkdf2", "hmac", "sha256", "kdf", "криптография", "спецификация")
        ),
        PharosGuideItem(
            id = "tech_arca_and_manifest",
            title = "Песочница Arca (Wasm), манифест и офлайн-сборка",
            body = "Файловые вложения, передаваемые в Arca (org.arca.viewer), обрабатываются парсерами на Safe Rust внутри песочницы WebAssembly (Wasm) без импортов и без разрешений Android. " +
                "Перед передачей временного URI через FileProvider приложение сверяет отпечаток официального сертификата подписи Arca. " +
                "Облачное копирование Android отключено (android:allowBackup=\"false\"), а офлайн-сборка полностью удаляет разрешения INTERNET и ACCESS_NETWORK_STATE.",
            keywords = listOf("arca", "org.arca.viewer", "safe rust", "wasm", "webassembly", "песочница", "сертификат", "allowBackup", "манифест")
        )
    )
)
