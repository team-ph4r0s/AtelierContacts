package team.pharos.calendar.ui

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
fun CalendarHelpGuideScreen(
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
        if (isRu) buildRussianCalendarGuideSections() else buildEnglishCalendarGuideSections()
    }

    PharosHelpGuideScreen(
        title = if (isRu) "Справка и руководство" else "Help & guide",
        subtitle = "PharosCalendar",
        sections = sections,
        onBack = onBack,
        modifier = modifier
    )
}

internal fun buildEnglishCalendarGuideSections(): List<PharosGuideSection> = listOf(
    gettingStartedSectionEn(),
    calendarsAndColorsSectionEn(),
    recurrenceAndFreeSlotsSectionEn(),
    remindersAndNotificationsSectionEn(),
    icsAndBackupSectionEn(),
    privacyAndEditionsSectionEn(),
    technicalDetailsSectionEn()
)

internal fun buildRussianCalendarGuideSections(): List<PharosGuideSection> = listOf(
    gettingStartedSectionRu(),
    calendarsAndColorsSectionRu(),
    recurrenceAndFreeSlotsSectionRu(),
    remindersAndNotificationsSectionRu(),
    icsAndBackupSectionRu(),
    privacyAndEditionsSectionRu(),
    technicalDetailsSectionRu()
)

private fun gettingStartedSectionEn() = PharosGuideSection(
    id = "getting_started",
    title = "Getting started",
    summary = "Agenda, Month, Grid, Year overview, and quick add phrases",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "views",
            title = "Agenda, Month, Grid & Year overview",
            body = "Switch between Agenda (upcoming list with search), Month (compact monthly calendar with day previews), " +
                "and Grid (Day, 3 days, Work week, or Full week). In Grid, long-press and drag an event to reschedule it, " +
                "or pull its bottom handle to adjust duration. Open Year overview from the top-right menu or the Month bar " +
                "to spot busy days at a glance and jump straight to any month.",
            keywords = listOf(
                "agenda", "month", "time grid", "grid", "day", "week", "3 days",
                "year", "overview", "heatmap", "drag", "reschedule", "resize", "start", "search"
            )
        ),
        PharosGuideItem(
            id = "quick_entry",
            title = "Quick add phrases",
            body = "Tap + on any schedule tab to type a natural phrase in English or Russian. " +
                "Dates, times, durations, @locations, repeat words, reminders, and task prefixes are recognized automatically. " +
                "Save phrases you use often as templates right inside the sheet.",
            keywords = listOf(
                "quick entry", "quick add", "natural language", "phrase", "tomorrow",
                "meeting", "duration", "location", "todo", "task", "remind", "template", "all day"
            ),
            codeExamples = listOf(
                PharosGuideCodeExample(
                    label = "Timed meeting with range",
                    code = "Meeting tomorrow 14:00-15:30 @Office"
                ),
                PharosGuideCodeExample(
                    label = "Meeting with duration & reminder",
                    code = "Meeting tomorrow 2pm 45m remind 15m"
                ),
                PharosGuideCodeExample(
                    label = "Repeating task",
                    code = "todo: Submit weekly report friday 17:00 weekly"
                ),
                PharosGuideCodeExample(
                    label = "All-day event",
                    code = "Conference next monday all day"
                )
            ),
            table = PharosGuideTable(
                headers = listOf("Part", "Examples", "Result"),
                rows = listOf(
                    listOf("Date", "today, tomorrow, next monday, 25.05", "Sets the event date"),
                    listOf("Time & range", "14:00-15:30, 2pm, 9:30", "Sets start time (and end when ranged)"),
                    listOf("Duration", "30m, 45m, 1h, 1.5h", "Sets length if no end time is given"),
                    listOf("Location", "@Office, @\"Room 4B\"", "Fills the location field"),
                    listOf("Repeat", "daily, weekly, monthly, yearly", "Adds a matching repeat schedule"),
                    listOf("Reminder", "remind 15m, remind 1h", "Adds an alert before start"),
                    listOf("Task", "todo: … / task: …", "Creates a checkable task instead of an event"),
                    listOf("All day", "all day", "Marks the event as all-day")
                ),
                caption = "Scroll horizontally to see every column."
            )
        )
    )
)

private fun gettingStartedSectionRu() = PharosGuideSection(
    id = "getting_started",
    title = "Начало работы",
    summary = "Повестка, месяц, сетка времени, обзор года и быстрое добавление",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "views",
            title = "Повестка, месяц, сетка времени и обзор года",
            body = "Переключайтесь между вкладками «Повестка» (список ближайших событий с поиском), «Месяц» (компактная сетка с событиями дня) " +
                "и «Сетка» (День, 3 дня, Будни, Неделя). В сетке времени удерживайте событие и перетащите его, чтобы перенести, " +
                "или потяните за нижний край, чтобы изменить длительность. Откройте «Обзор года» через меню в правом верхнем углу " +
                "или из шапки месяца, чтобы увидеть загруженность по дням и перейти к нужному месяцу.",
            keywords = listOf(
                "повестка", "лента", "месяц", "сетка", "время", "день", "неделя", "3 дня",
                "год", "обзор года", "тепловая карта", "перенести", "перетащить", "длительность", "поиск"
            )
        ),
        PharosGuideItem(
            id = "quick_entry",
            title = "Быстрое добавление фразой",
            body = "Нажмите + на любой вкладке расписания и введите фразу на русском или английском. " +
                "Даты, время, длительность, @место, повторение, напоминания и задачи распознаются автоматически. " +
                "Частые фразы можно сохранять как шаблоны прямо в окне добавления.",
            keywords = listOf(
                "быстрый ввод", "быстрое добавление", "естественный язык", "фраза",
                "завтра", "встреча", "длительность", "место", "задача", "напомнить", "шаблон", "весь день"
            ),
            codeExamples = listOf(
                PharosGuideCodeExample(
                    label = "Встреча с интервалом времени",
                    code = "Встреча завтра 14:00-15:30 @Офис"
                ),
                PharosGuideCodeExample(
                    label = "С длительностью и напоминанием",
                    code = "Созвон завтра 14:00 45м напомнить 15м"
                ),
                PharosGuideCodeExample(
                    label = "Повторяющаяся задача",
                    code = "задача: Отправить отчёт пятница 17:00 еженедельно"
                ),
                PharosGuideCodeExample(
                    label = "Событие на весь день",
                    code = "Конференция понедельник весь день"
                )
            ),
            table = PharosGuideTable(
                headers = listOf("Элемент", "Примеры", "Результат"),
                rows = listOf(
                    listOf("Дата", "сегодня, завтра, пятница, 25.05", "Устанавливает дату события"),
                    listOf("Время и интервал", "14:00-15:30, 9:30, 14:00", "Задаёт начало (и конец при интервале)"),
                    listOf("Длительность", "30м, 45м, 1ч, 1.5ч", "Задаёт продолжительность"),
                    listOf("Место", "@Офис, @\"Зал 4\"", "Заполняет поле места"),
                    listOf("Повтор", "ежедневно, еженедельно, ежемесячно", "Добавляет расписание повторения"),
                    listOf("Напоминание", "напомнить 15м, напомни за 15 мин", "Добавляет уведомление до начала"),
                    listOf("Задача", "задача: … / todo: …", "Создаёт задачу с флажком"),
                    listOf("Весь день", "весь день", "Помечает событие как на весь день")
                ),
                caption = "Прокрутите таблицу в сторону, чтобы увидеть все столбцы."
            )
        )
    )
)

private fun calendarsAndColorsSectionEn() = PharosGuideSection(
    id = "calendars_colors",
    title = "Calendars",
    summary = "Local calendars, colors, visibility, and read-only device or birthday calendars",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "local_calendars",
            title = "Local calendars, colors & visibility",
            body = "Open Settings → Calendar & data → Manage calendars to create separate local calendars such as Personal, Work, or Family. " +
                "Give each calendar its own color, rename it anytime, and toggle its checkbox to hide or show events without deleting anything.",
            keywords = listOf("calendar", "local", "color", "visibility", "hide", "show", "default", "manage")
        ),
        PharosGuideItem(
            id = "readonly_and_no_write_permission",
            title = "Device & birthday calendars (read-only)",
            body = "PharosCalendar can show calendars synced with your device and annual birthdays from your contacts. " +
                "Both sources are strictly read-only: the app never asks for calendar write access and cannot edit, overwrite, or delete events in external accounts. " +
                "Every event you create or change stays safely in your local PharosCalendar storage.",
            keywords = listOf(
                "device", "system", "birthday", "contacts", "read-only", "readonly",
                "permission", "account", "external"
            ),
            callout = PharosGuideCallout(
                title = "External calendars stay untouched",
                body = "PharosCalendar only reads device calendars and contact birthdays — it never writes back to external accounts. " +
                    "Hide either source anytime in Settings.",
                tone = PharosCalloutTone.INFO
            )
        )
    )
)

private fun calendarsAndColorsSectionRu() = PharosGuideSection(
    id = "calendars_colors",
    title = "Календари",
    summary = "Локальные календари, цвета, видимость, календари устройства и дни рождения",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "local_calendars",
            title = "Локальные календари, цвета и видимость",
            body = "Откройте «Настройки» → «Календарь и данные» → «Управление календарями», чтобы создать отдельные локальные календари — например, «Личный», «Работа» или «Семья». " +
                "Назначьте каждому свой цвет, переименовывайте в любое время и скрывайте ненужные календари флажком без удаления событий.",
            keywords = listOf("календарь", "локальный", "цвет", "видимость", "скрыть", "показать", "управление")
        ),
        PharosGuideItem(
            id = "readonly_and_no_write_permission",
            title = "Календари устройства и дни рождения (только чтение)",
            body = "PharosCalendar может показывать системные календари устройства и ежегодные дни рождения из контактов. " +
                "Оба источника открываются строго для чтения: приложение не запрашивает права на запись и не может изменить или удалить события во внешних аккаунтах. " +
                "Все созданные и изменённые события хранятся только локально внутри PharosCalendar.",
            keywords = listOf(
                "системный", "устройство", "день рождения", "контакты", "только чтение",
                "разрешение", "аккаунт", "внешний"
            ),
            callout = PharosGuideCallout(
                title = "Внешние календари остаются нетронутыми",
                body = "PharosCalendar только читает календари устройства и дни рождения из контактов и ничего не меняет во внешних аккаунтах. " +
                    "Любой из этих источников можно скрыть в настройках.",
                tone = PharosCalloutTone.INFO
            )
        )
    )
)

private fun recurrenceAndFreeSlotsSectionEn() = PharosGuideSection(
    id = "recurrence_free_slots",
    title = "Repeats & free time",
    summary = "Repeating schedules, skipped dates, clock-change accuracy, and Find free time",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "recurrence_rules",
            title = "Repeating events, skipped dates & clock changes",
            body = "Set events to repeat daily, weekly, monthly, or yearly with custom intervals, chosen weekdays, a repeat count, or an end date. " +
                "Complex imported schedules — such as the last Friday of each month or individually skipped dates — are kept accurately. " +
                "Timed repeating events keep their local clock hour across seasonal clock changes, so a 9:00 AM standup stays at 9:00 AM.",
            keywords = listOf(
                "repeat", "repeating", "recurrence", "daily", "weekly", "monthly", "yearly",
                "exception", "skipped", "daylight saving", "clock change", "timezone"
            )
        ),
        PharosGuideItem(
            id = "free_slot_finder",
            title = "Find free time never hides busy plans",
            body = "Open Find free time from the top-right menu on any schedule tab to pick a duration, preferred hours, and search range. " +
                "Filters only narrow which open windows are shown — busy events from your visible calendars are always respected, " +
                "so suggested slots will not overlap existing plans. Tap any free slot to open the event editor prefilled with that date and time.",
            keywords = listOf("free slot", "free time", "available", "busy", "search", "conflict", "finder", "duration")
        )
    )
)

private fun recurrenceAndFreeSlotsSectionRu() = PharosGuideSection(
    id = "recurrence_free_slots",
    title = "Повторы и свободное время",
    summary = "Повторяющиеся события, пропущенные даты, перевод часов и поиск свободного времени",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "recurrence_rules",
            title = "Повторения, исключения и сохранение времени",
            body = "Настраивайте повторение каждый день, неделю, месяц или год с нужным интервалом, выбранными днями недели, числом повторов или датой окончания. " +
                "Сложные импортированные расписания — например, последняя пятница месяца или отдельные пропущенные даты — сохраняются точно. " +
                "При сезонном переводе часов встреча остаётся на привычном местном времени: созвон в 09:00 так и останется в 09:00.",
            keywords = listOf(
                "повтор", "повторение", "ежедневно", "еженедельно", "ежемесячно", "ежегодно",
                "исключение", "перевод часов", "часовой пояс"
            )
        ),
        PharosGuideItem(
            id = "free_slot_finder",
            title = "Поиск свободного времени всегда учитывает занятые слоты",
            body = "Откройте «Свободное время» через меню в правом верхнем углу на любой вкладке расписания, выберите длительность, удобные часы и период поиска. " +
                "Фильтры сужают только список подходящих окон и никогда не скрывают занятые события из видимых календарей, " +
                "поэтому предложенное время не пересечётся с вашими планами. Нажмите на любой интервал, чтобы открыть редактор с подставленной датой и временем.",
            keywords = listOf("свободное время", "слот", "интервал", "окно", "занято", "поиск", "конфликт", "пересечение", "длительность")
        )
    )
)

private fun remindersAndNotificationsSectionEn() = PharosGuideSection(
    id = "reminders_notifications",
    title = "Reminders",
    summary = "Default alerts, reboot-safe snoozing, hidden lock-screen details, and exact timing",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "snooze_and_defaults",
            title = "Default reminders & reboot-safe snoozing",
            body = "Choose a default reminder lead time in Settings → Calendar & data, or override it on individual events. " +
                "When a reminder arrives, you can snooze it directly from the notification. Snoozed reminders are saved locally " +
                "and restored automatically after your phone restarts so you do not miss rescheduled alerts.",
            keywords = listOf("reminder", "notification", "snooze", "reboot", "restart", "default", "alert")
        ),
        PharosGuideItem(
            id = "lock_screen_privacy",
            title = "Hidden details on the lock screen",
            body = "While your screen is locked, reminder notifications show only a generic alert instead of event titles, locations, or notes. " +
                "Full event details appear only after you unlock your phone.",
            keywords = listOf("lock screen", "privacy", "hidden", "redacted", "notification", "sensitive")
        ),
        PharosGuideItem(
            id = "exact_alarm",
            title = "On-time reminders & battery saving",
            body = "Recent Android versions may delay background alerts to save battery. " +
                "Allowing exact alarms in system settings lets PharosCalendar notify you at the exact scheduled minute " +
                "instead of waiting for the next power-saving window.",
            keywords = listOf("exact alarm", "exact reminder", "alarm", "permission", "delay", "battery", "late", "timing")
        )
    )
)

private fun remindersAndNotificationsSectionRu() = PharosGuideSection(
    id = "reminders_notifications",
    title = "Напоминания",
    summary = "Уведомления по умолчанию, перенос после перезагрузки, скрытие на экране блокировки и точное время",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "snooze_and_defaults",
            title = "Напоминание по умолчанию и сохранение отложенных сигналов",
            body = "Задайте время напоминания по умолчанию в «Настройки» → «Календарь и данные» или измените его для конкретного события. " +
                "Прямо из уведомления напоминание можно отложить. Отложенные сигналы сохраняются локально и автоматически восстанавливаются " +
                "после перезагрузки телефона.",
            keywords = listOf("напоминание", "уведомление", "отложить", "перезагрузка", "по умолчанию", "сигнал")
        ),
        PharosGuideItem(
            id = "lock_screen_privacy",
            title = "Скрытие деталей на экране блокировки",
            body = "Пока экран заблокирован, уведомления о событиях показывают только нейтральную подпись без названий, адресов и заметок. " +
                "Полное содержимое напоминания появляется только после разблокировки телефона.",
            keywords = listOf("экран блокировки", "приватность", "скрытие", "скрыть", "уведомление", "конфиденциальность")
        ),
        PharosGuideItem(
            id = "exact_alarm",
            title = "Точные напоминания и экономия заряда",
            body = "Новые версии Android могут задерживать фоновые сигналы ради экономии батареи. " +
                "Если разрешить точные будильники в системных настройках, PharosCalendar будет напоминать о событиях ровно в назначенную минуту, " +
                "без опозданий.",
            keywords = listOf("точный будильник", "точное напоминание", "будильник", "разрешение", "задержка", "батарея", "вовремя")
        )
    )
)

private fun icsAndBackupSectionEn() = PharosGuideSection(
    id = "ics_backup",
    title = "Backup & .ics",
    summary = "Calendar files (.ics), encrypted .phvault archives, and local folder sync",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "ics_compat",
            title = "Importing & exporting calendar files (.ics)",
            body = "Import and export calendar files (.ics) in Settings → Calendar & data, or share a single event from its detail sheet. " +
                "Files from desktop calendars and older Cyrillic schedules open cleanly without garbled text, and all-day events stay anchored " +
                "to their calendar date even when you travel across time zones.",
            keywords = listOf("ics", "calendar file", "import", "export", "time zone", "cyrillic", "all-day", "travel", "share")
        ),
        PharosGuideItem(
            id = "backup_comparison",
            title = "Choosing between .phvault, local folder sync & .ics",
            body = "Open Settings → Privacy & data for encrypted backups and local folder sync.",
            keywords = listOf("backup", "phvault", "vault", "folder", "sync", "encrypted", "passphrase", "ics", "compare"),
            table = PharosGuideTable(
                headers = listOf("Option", "What's included", "Protection", "Best for"),
                rows = listOf(
                    listOf(
                        ".phvault backup",
                        "Local calendars, events, tasks, and quick templates",
                        "Encrypted with your passphrase",
                        "Full private backups and moving to a new phone"
                    ),
                    listOf(
                        "Local folder sync",
                        "Encrypted copy in a folder you choose on this device",
                        "Encrypted with your passphrase",
                        "Regular offline backups without cloud accounts"
                    ),
                    listOf(
                        "Calendar file (.ics)",
                        "Events and tasks for other calendar apps",
                        "Unencrypted (plain file)",
                        "Sharing events or importing from another calendar"
                    )
                ),
                caption = "Scroll horizontally to see every column."
            ),
            callout = PharosGuideCallout(
                title = "Forgotten passphrases cannot be recovered",
                body = "PharosCalendar never stores your backup passphrase and has no reset button. " +
                    "Plain .ics files have no password, so prefer .phvault or local folder sync for private backups.",
                tone = PharosCalloutTone.CAUTION
            )
        )
    )
)

private fun icsAndBackupSectionRu() = PharosGuideSection(
    id = "ics_backup",
    title = "Копии и .ics",
    summary = "Файлы календаря (.ics), зашифрованные архивы .phvault и локальная папка",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "ics_compat",
            title = "Импорт и экспорт файлов календаря (.ics)",
            body = "Импортируйте и экспортируйте файлы календаря (.ics) в «Настройки» → «Календарь и данные» " +
                "или делитесь отдельным событием из его карточки. " +
                "Файлы из настольных программ и старые кириллические календари открываются без искажения текста, " +
                "а события на весь день остаются на своей дате даже при смене часового пояса.",
            keywords = listOf("ics", "файл календаря", "импорт", "экспорт", "часовой пояс", "кириллица", "весь день", "поделиться")
        ),
        PharosGuideItem(
            id = "backup_comparison",
            title = "Что выбрать: .phvault, локальную папку или .ics",
            body = "Зашифрованные копии и синхронизация с локальной папкой находятся в «Настройки» → «Приватность и данные».",
            keywords = listOf("резервная копия", "phvault", "архив", "папка", "синхронизация", "шифрование", "пароль", "ics"),
            table = PharosGuideTable(
                headers = listOf("Способ", "Что входит", "Защита", "Для чего подходит"),
                rows = listOf(
                    listOf(
                        "Архив .phvault",
                        "Локальные календари, события, задачи и шаблоны",
                        "Шифруется вашей парольной фразой",
                        "Полные приватные копии и переезд на другой телефон"
                    ),
                    listOf(
                        "Локальная папка",
                        "Зашифрованная копия в выбранной папке на устройстве",
                        "Шифруется вашей парольной фразой",
                        "Регулярные офлайн-копии без облачных аккаунтов"
                    ),
                    listOf(
                        "Файл календаря (.ics)",
                        "События и задачи для других календарей",
                        "Без шифрования (обычный файл)",
                        "Передача событий или перенос из другого приложения"
                    )
                ),
                caption = "Прокрутите таблицу в сторону, чтобы увидеть все столбцы."
            ),
            callout = PharosGuideCallout(
                title = "Забытую парольную фразу нельзя восстановить",
                body = "PharosCalendar не хранит пароли от архивов и не имеет кнопки сброса. " +
                    "Обычные файлы .ics не защищены паролем — для личных копий используйте .phvault или локальную папку.",
                tone = PharosCalloutTone.CAUTION
            )
        )
    )
)

private fun privacyAndEditionsSectionEn() = PharosGuideSection(
    id = "privacy_editions",
    title = "Privacy",
    summary = "Offline vs Standard edition, no tracking, and local Network log",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "editions",
            title = "Offline edition vs Standard edition",
            body = "The Offline edition removes network access completely and disables release checks and cloud sync. " +
                "Local calendars, repeating events, Find free time, reminders, calendar file (.ics) import and export, encrypted .phvault backups, " +
                "and local folder sync work identically in both editions.",
            keywords = listOf("offline", "standard", "edition", "network", "internet", "updates")
        ),
        PharosGuideItem(
            id = "zero_telemetry",
            title = "No tracking & Network log",
            body = "PharosCalendar contains no analytics, no ad modules, no crash trackers, and no background data collection. " +
                "Open Settings → Privacy & data → Network log to review outbound requests " +
                "(such as optional release checks in the Standard edition). " +
                "Log entries never contain passphrases, keys, or event details.",
            keywords = listOf("privacy", "telemetry", "analytics", "ads", "tracking", "network", "log")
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
                "Локальные календари, повторения, поиск свободного времени, напоминания, импорт и экспорт файлов календаря (.ics), архивы .phvault " +
                "и локальная папка одинаково работают в обеих версиях.",
            keywords = listOf("офлайн", "стандартная", "версия", "сеть", "интернет", "обновления")
        ),
        PharosGuideItem(
            id = "zero_telemetry",
            title = "Без телеметрии и с журналом сети",
            body = "В PharosCalendar нет аналитики, рекламных модулей, трекеров и скрытого сбора данных. " +
                "В «Настройки» → «Приватность и данные» → «Журнал сети» можно проверить исходящие запросы " +
                "(например, проверку релизов в стандартной версии). Пароли, ключи и содержание событий в журнал не попадают.",
            keywords = listOf("приватность", "телеметрия", "аналитика", "реклама", "трекеры", "журнал", "сеть")
        )
    )
)

private fun technicalDetailsSectionEn() = PharosGuideSection(
    id = HELP_TECHNICAL_DETAILS_SECTION_ID,
    title = "Technical details",
    summary = "Android permissions, notification & PendingIntent flags, RFC 5545 / .ics compatibility, and backup crypto",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "tech_notifications_and_alarms",
            title = "Lock-screen privacy, PendingIntent & alarm APIs",
            body = "Reminder notifications unconditionally apply NotificationCompat.VISIBILITY_PRIVATE together with a redacted publicVersion " +
                "so event titles and locations stay hidden while the screen is locked. Alarm and home-screen widget intents enforce " +
                "PendingIntent.FLAG_IMMUTABLE. On Android 12+, PharosCalendar checks AlarmManager.canScheduleExactAlarms() for user-granted " +
                "SCHEDULE_EXACT_ALARM and falls back to setAndAllowWhileIdle() when exact alarms are not allowed.",
            keywords = listOf(
                "VISIBILITY_PRIVATE", "publicVersion", "FLAG_IMMUTABLE", "PendingIntent",
                "SCHEDULE_EXACT_ALARM", "canScheduleExactAlarms", "setAndAllowWhileIdle", "NotificationCompat"
            )
        ),
        PharosGuideItem(
            id = "tech_permissions_and_manifest",
            title = "Read-only permissions, manifest guards & Offline build",
            body = "Device calendars and contact birthdays request only READ_CALENDAR and READ_CONTACTS; WRITE_CALENDAR is never declared or requested. " +
                "Android Auto Backup and automatic device transfers are disabled (android:allowBackup=\"false\"), cleartext HTTP traffic is blocked, " +
                "screen protection applies WindowManager.LayoutParams.FLAG_SECURE, and the Offline flavor strips INTERNET and ACCESS_NETWORK_STATE in its manifest.",
            keywords = listOf(
                "READ_CALENDAR", "READ_CONTACTS", "WRITE_CALENDAR", "allowBackup",
                "FLAG_SECURE", "INTERNET", "ACCESS_NETWORK_STATE", "manifest"
            )
        ),
        PharosGuideItem(
            id = "tech_ics_and_rrule",
            title = "RFC 5545 recurrence & .ics interoperability",
            body = "Recurrence expansion implements RFC 5545 RRULE schedules (DAILY, WEEKLY, MONTHLY, YEARLY) with custom INTERVAL, BYDAY, BYMONTHDAY, " +
                "BYSETPOS, COUNT, UNTIL, EXDATE, and RDATE while preserving local wall-clock times across DST transitions. " +
                "The .ics codec maps Windows TZID names to IANA zones, decodes UTF-8 and legacy Windows-1251 (CP1251) Cyrillic files, " +
                "keeps VALUE=DATE all-day entries date-anchored without timezone drift, and enforces bounded payload and nesting limits.",
            keywords = listOf(
                "RFC 5545", "rrule", "DAILY", "WEEKLY", "MONTHLY", "YEARLY", "BYSETPOS",
                "EXDATE", "RDATE", "DST", "Windows TZID", "TZID", "Win-1251", "CP1251", "VALUE=DATE", "IANA"
            )
        ),
        PharosGuideItem(
            id = "tech_vault_crypto",
            title = "Encrypted .phvault format & key derivation",
            body = "Encrypted backups and folder sync snapshots use the authenticated PHAR02 container with AES-256-GCM (AEAD) " +
                "and PBKDF2-HMAC-SHA256 key derivation from your passphrase. Temporary passphrase character arrays are zeroized " +
                "in memory immediately after encryption or decryption.",
            keywords = listOf("PHAR02", "AES-256-GCM", "AEAD", "PBKDF2", "HMAC", "SHA256", "cryptography", "zeroize")
        )
    )
)

private fun technicalDetailsSectionRu() = PharosGuideSection(
    id = HELP_TECHNICAL_DETAILS_SECTION_ID,
    title = "Технические подробности",
    summary = "Разрешения Android, флаги уведомлений и PendingIntent, совместимость RFC 5545 / .ics и шифрование архивов",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "tech_notifications_and_alarms",
            title = "Флаги уведомлений, PendingIntent и планирование сигналов",
            body = "Уведомления о напоминаниях всегда используют NotificationCompat.VISIBILITY_PRIVATE и обезличенную publicVersion, " +
                "чтобы названия и места событий не отображались на экране блокировки. Все намерения будильников и виджетов задают " +
                "PendingIntent.FLAG_IMMUTABLE. На Android 12+ приложение проверяет AlarmManager.canScheduleExactAlarms() для разрешения " +
                "SCHEDULE_EXACT_ALARM и безопасно переходит на setAndAllowWhileIdle(), если точные сигналы отключены.",
            keywords = listOf(
                "VISIBILITY_PRIVATE", "publicVersion", "FLAG_IMMUTABLE", "PendingIntent",
                "SCHEDULE_EXACT_ALARM", "canScheduleExactAlarms", "setAndAllowWhileIdle", "NotificationCompat"
            )
        ),
        PharosGuideItem(
            id = "tech_permissions_and_manifest",
            title = "Разрешения только на чтение, манифест и офлайн-сборка",
            body = "Для показа системных календарей и дней рождения запрашиваются только READ_CALENDAR и READ_CONTACTS; разрешение WRITE_CALENDAR " +
                "не объявляется и не запрашивается. Облачное копирование Android отключено (android:allowBackup=\"false\"), незашифрованный трафик запрещён, " +
                "защита экрана применяет WindowManager.LayoutParams.FLAG_SECURE, а офлайн-сборка удаляет INTERNET и ACCESS_NETWORK_STATE в манифесте.",
            keywords = listOf(
                "READ_CALENDAR", "READ_CONTACTS", "WRITE_CALENDAR", "allowBackup",
                "FLAG_SECURE", "INTERNET", "ACCESS_NETWORK_STATE", "манифест"
            )
        ),
        PharosGuideItem(
            id = "tech_ics_and_rrule",
            title = "Правила повторения RFC 5545 и совместимость .ics",
            body = "Движок повторений поддерживает правила RFC 5545 RRULE (DAILY, WEEKLY, MONTHLY, YEARLY), INTERVAL, BYDAY, BYMONTHDAY, " +
                "BYSETPOS, COUNT, UNTIL, EXDATE и RDATE, сохраняя локальное время при переходах DST. " +
                "Кодек .ics сопоставляет Windows TZID с зонами IANA, читает UTF-8 и старые кириллические файлы Windows-1251 (CP1251), " +
                "сохраняет события на весь день с VALUE=DATE без сдвига даты и применяет строгие лимиты размера и вложенности.",
            keywords = listOf(
                "RFC 5545", "rrule", "DAILY", "WEEKLY", "MONTHLY", "YEARLY", "BYSETPOS",
                "EXDATE", "RDATE", "DST", "Windows TZID", "TZID", "Win-1251", "CP1251", "VALUE=DATE", "IANA"
            )
        ),
        PharosGuideItem(
            id = "tech_vault_crypto",
            title = "Формат архивов .phvault и вывод ключей",
            body = "Зашифрованные копии и снимки локальной папки используют аутентифицированный контейнер PHAR02 с шифрованием AES-256-GCM (AEAD) " +
                "и выводом ключа из парольной фразы через PBKDF2-HMAC-SHA256. Временные массивы символов парольной фразы затираются " +
                "в памяти сразу после шифрования или расшифровки.",
            keywords = listOf("PHAR02", "AES-256-GCM", "AEAD", "PBKDF2", "HMAC", "SHA256", "криптография", "затирание")
        )
    )
)
