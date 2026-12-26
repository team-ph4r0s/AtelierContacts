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

private fun buildEnglishCalendarGuideSections(): List<PharosGuideSection> = listOf(
    gettingStartedSectionEn(),
    calendarsAndColorsSectionEn(),
    recurrenceAndFreeSlotsSectionEn(),
    remindersAndNotificationsSectionEn(),
    icsAndBackupSectionEn(),
    privacyAndEditionsSectionEn()
)

private fun buildRussianCalendarGuideSections(): List<PharosGuideSection> = listOf(
    gettingStartedSectionRu(),
    calendarsAndColorsSectionRu(),
    recurrenceAndFreeSlotsSectionRu(),
    remindersAndNotificationsSectionRu(),
    icsAndBackupSectionRu(),
    privacyAndEditionsSectionRu()
)

private fun gettingStartedSectionEn() = PharosGuideSection(
    id = "getting_started",
    title = "Getting started",
    summary = "Agenda, Month, Time Grid, Year Heatmap, and Quick Entry syntax",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "views",
            title = "Agenda, Month, Time Grid & Year Heatmap",
            body = "Switch between Agenda (upcoming list with search), Month (compact monthly calendar with day previews), " +
                "and Time Grid (Day, 3 days, Work week, or Full week). In Time Grid, long-press and drag an event to reschedule it, " +
                "or pull its bottom handle to adjust duration. Tap the grid icon in Agenda or Month to open the Year Heatmap " +
                "and jump directly to any month.",
            keywords = listOf(
                "agenda", "month", "time grid", "grid", "day", "week", "3 days",
                "year", "heatmap", "drag", "reschedule", "resize", "start", "search"
            )
        ),
        PharosGuideItem(
            id = "quick_entry",
            title = "Quick Entry syntax",
            body = "Tap + on any schedule tab to type a natural phrase in English or Russian. " +
                "Dates, times, durations, @locations, recurrence words, reminders, and task prefixes are detected automatically. " +
                "Save frequent phrases as reusable templates right inside the sheet.",
            keywords = listOf(
                "quick entry", "quick add", "natural language", "syntax", "tomorrow",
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
                    label = "Recurring task",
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
                    listOf("Repeat", "daily, weekly, monthly, yearly", "Adds a matching repeat rule"),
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
    summary = "Лента, месяц, сетка времени, тепловая карта года и быстрый ввод",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "views",
            title = "Лента, месяц, сетка времени и год",
            body = "Переключайтесь между разделами «Лента» (список ближайших событий с поиском), «Месяц» (компактная сетка с событиями дня) " +
                "и «Сетка» (День, 3 дня, Рабочая неделя, Неделя). В сетке времени удерживайте событие и перетащите его, чтобы перенести, " +
                "или потяните за нижний край, чтобы изменить длительность. Иконка сетки в «Ленте» и «Месяце» открывает тепловую карту года " +
                "для быстрого перехода к нужному месяцу.",
            keywords = listOf(
                "лента", "месяц", "сетка", "время", "день", "неделя", "3 дня",
                "год", "тепловая карта", "перенести", "перетащить", "длительность", "поиск"
            )
        ),
        PharosGuideItem(
            id = "quick_entry",
            title = "Синтаксис быстрого ввода",
            body = "Нажмите + на любой вкладке расписания и введите фразу на русском или английском. " +
                "Даты, время, длительность, @место, повторение, напоминания и задачи распознаются автоматически. " +
                "Частые фразы можно сохранять как шаблоны прямо в окне ввода.",
            keywords = listOf(
                "быстрый ввод", "быстрое добавление", "естественный язык", "синтаксис",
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
                    listOf("Повтор", "ежедневно, еженедельно, ежемесячно", "Добавляет правило повторения"),
                    listOf("Напоминание", "напомнить 15м, remind 1h", "Добавляет уведомление до начала"),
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
    title = "Calendars, colors & read-only sources",
    summary = "Manage local calendars, visibility, system calendars, and birthdays",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "local_calendars",
            title = "Local calendars, colors & visibility",
            body = "Open Settings -> Manage calendars to create separate local calendars such as Personal, Work, or Family. " +
                "Assign each calendar a color, rename it anytime, and toggle its visibility checkbox to keep your schedule focused " +
                "without deleting any events.",
            keywords = listOf("calendar", "local", "color", "visibility", "hide", "show", "default", "manage")
        ),
        PharosGuideItem(
            id = "readonly_and_no_write_permission",
            title = "System & birthday calendars (no write permission needed)",
            body = "PharosCalendar can display your device's synced system calendars and annual birthdays from your contacts. " +
                "Both sources are strictly read-only, which is why the app never asks for WRITE_CALENDAR permission: " +
                "it cannot modify, overwrite, or delete events inside external accounts or system calendars. " +
                "All events you create and edit stay safely inside your local PharosCalendar storage.",
            keywords = listOf(
                "system", "birthday", "contacts", "read-only", "readonly",
                "write_calendar", "read_calendar", "permission", "account", "external"
            ),
            callout = PharosGuideCallout(
                title = "External calendars are never modified",
                body = "Because WRITE_CALENDAR is intentionally not requested, PharosCalendar can only read device calendars and contact birthdays. " +
                    "Hide either source anytime in Settings.",
                tone = PharosCalloutTone.INFO
            )
        )
    )
)

private fun calendarsAndColorsSectionRu() = PharosGuideSection(
    id = "calendars_colors",
    title = "Календари, цвета и источники только для чтения",
    summary = "Локальные календари, видимость, системные календари и дни рождения",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "local_calendars",
            title = "Локальные календари, цвета и видимость",
            body = "Откройте «Настройки» -> «Управление календарями», чтобы создать отдельные локальные календари — например, «Личное», «Работа» или «Семья». " +
                "Назначайте каждому свой цвет, переименовывайте в любое время и скрывайте ненужные календари флажком без удаления событий.",
            keywords = listOf("календарь", "локальный", "цвет", "видимость", "скрыть", "показать", "управление")
        ),
        PharosGuideItem(
            id = "readonly_and_no_write_permission",
            title = "Системные календари и дни рождения (без права записи)",
            body = "PharosCalendar умеет показывать системные календари устройства и ежегодные дни рождения из контактов. " +
                "Оба источника работают строго в режиме чтения, поэтому приложению НЕ нужно разрешение WRITE_CALENDAR: " +
                "оно физически не может изменить или удалить события в ваших внешних аккаунтах и системных календарях. " +
                "Все ваши новые и изменённые события хранятся только локально внутри PharosCalendar.",
            keywords = listOf(
                "системный", "день рождения", "контакты", "только чтение",
                "write_calendar", "read_calendar", "разрешение", "аккаунт", "внешний"
            ),
            callout = PharosGuideCallout(
                title = "Внешние календари никогда не изменяются",
                body = "Разрешение WRITE_CALENDAR намеренно не запрашивается: PharosCalendar только читает системные календари и дни рождения. " +
                    "Любой из этих источников можно отключить в настройках.",
                tone = PharosCalloutTone.INFO
            )
        )
    )
)

private fun recurrenceAndFreeSlotsSectionEn() = PharosGuideSection(
    id = "recurrence_free_slots",
    title = "Recurrence & Free Slot Finder",
    summary = "Repeating rules, exceptions, daylight saving safety, and open time search",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "recurrence_rules",
            title = "Repeating rules, exceptions & DST preservation",
            body = "Create repeating events using DAILY, WEEKLY, MONTHLY, or YEARLY schedules with custom intervals, " +
                "specific weekdays, end counts, or until dates. Advanced imported rules including BYSETPOS " +
                "(for example, the last Friday of each month) and skipped dates (EXDATE) are preserved accurately. " +
                "Timed recurrences keep their wall-clock hour across daylight saving time transitions, so a 9:00 AM standup " +
                "stays at 9:00 AM after clocks shift.",
            keywords = listOf(
                "recurrence", "repeat", "rrule", "daily", "weekly", "monthly", "yearly",
                "bysetpos", "exdate", "exception", "dst", "daylight", "wall-clock", "timezone"
            )
        ),
        PharosGuideItem(
            id = "free_slot_finder",
            title = "Free Slot Finder never hides busy slots",
            body = "Tap the free-time icon in the top bar to pick a duration, time-of-day window, and search range. " +
                "Search filters only shape which candidate windows are shown — busy events from your visible calendars are never hidden " +
                "when calculating availability, so suggested slots do not collide with existing plans. " +
                "Tap any suggested slot to open the event editor prefilled with that date and time.",
            keywords = listOf("free slot", "free time", "available", "busy", "search", "conflict", "finder", "duration")
        )
    )
)

private fun recurrenceAndFreeSlotsSectionRu() = PharosGuideSection(
    id = "recurrence_free_slots",
    title = "Повторения и поиск свободного времени",
    summary = "Правила повтора, исключения, переход на летнее/зимнее время и свободные окна",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "recurrence_rules",
            title = "Правила повтора, исключения и сохранение локального времени",
            body = "Создавайте повторяющиеся события по правилам DAILY, WEEKLY, MONTHLY и YEARLY с нужным интервалом, " +
                "выбранными днями недели, числом повторов или датой окончания. Сложные импортированные правила, включая BYSETPOS " +
                "(например, последняя пятница месяца) и исключённые даты (EXDATE), обрабатываются точно. " +
                "При переходе на летнее или зимнее время (DST) сохраняется локальное время на часах: встреча в 09:00 останется в 09:00.",
            keywords = listOf(
                "повтор", "повторение", "rrule", "daily", "weekly", "monthly", "yearly",
                "bysetpos", "exdate", "исключение", "dst", "перевод часов", "часовой пояс"
            )
        ),
        PharosGuideItem(
            id = "free_slot_finder",
            title = "Поиск свободного времени никогда не скрывает занятые слоты",
            body = "Нажмите иконку свободного времени в верхней панели, выберите длительность, удобные часы и горизонт поиска. " +
                "Фильтр поиска влияет только на отображаемые окна и никогда не скрывает занятые события из видимых календарей, " +
                "поэтому предложенное время не пересечётся с вашими планами. " +
                "Нажатие на любой слот открывает редактор с уже подставленной датой и временем.",
            keywords = listOf("свободное время", "слот", "окно", "занято", "поиск", "конфликт", "пересечение", "длительность")
        )
    )
)

private fun remindersAndNotificationsSectionEn() = PharosGuideSection(
    id = "reminders_notifications",
    title = "Reminders & notifications",
    summary = "Snoozing across reboots, lock-screen privacy, and exact alarms",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "snooze_and_defaults",
            title = "Default reminders & reboot-safe snoozing",
            body = "Choose a default reminder lead time in Settings -> Calendar & data, or override it on individual events. " +
                "When a reminder fires, you can snooze it directly from the notification. Snoozed reminders are saved locally " +
                "and restored automatically after a device reboot so you do not miss rescheduled alerts.",
            keywords = listOf("reminder", "notification", "snooze", "reboot", "restart", "default", "alert")
        ),
        PharosGuideItem(
            id = "lock_screen_privacy",
            title = "Lock-screen privacy (VISIBILITY_PRIVATE)",
            body = "Reminder notifications use VISIBILITY_PRIVATE so Android hides sensitive event titles and details while your screen is locked, " +
                "revealing them only after you unlock your device.",
            keywords = listOf("lock screen", "privacy", "visibility_private", "hidden", "notification", "sensitive")
        ),
        PharosGuideItem(
            id = "exact_alarm",
            title = "Exact-alarm permission",
            body = "Modern Android versions restrict exact background wakeups to save battery. " +
                "Allowing exact-alarm permission lets PharosCalendar deliver event alerts at the exact scheduled minute " +
                "instead of deferring them to the next battery-saving window.",
            keywords = listOf("exact alarm", "alarm", "permission", "delay", "battery", "late", "timing")
        )
    )
)

private fun remindersAndNotificationsSectionRu() = PharosGuideSection(
    id = "reminders_notifications",
    title = "Напоминания и уведомления",
    summary = "Отложенные сигналы после перезагрузки, приватность на экране блокировки и точные будильники",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "snooze_and_defaults",
            title = "Напоминание по умолчанию и сохранение отложенных сигналов",
            body = "Задайте время напоминания по умолчанию в «Настройки» -> «Календарь и данные» или измените его для конкретного события. " +
                "Из уведомления напоминание можно отложить. Отложенные сигналы сохраняются локально и автоматически восстанавливаются " +
                "после перезагрузки телефона.",
            keywords = listOf("напоминание", "уведомление", "отложить", "перезагрузка", "по умолчанию", "сигнал")
        ),
        PharosGuideItem(
            id = "lock_screen_privacy",
            title = "Приватность на экране блокировки (VISIBILITY_PRIVATE)",
            body = "Уведомления о событиях используют режим VISIBILITY_PRIVATE: на заблокированном экране Android скрывает личные детали " +
                "и показывает полное содержимое только после разблокировки устройства.",
            keywords = listOf("экран блокировки", "приватность", "visibility_private", "скрыть", "уведомление")
        ),
        PharosGuideItem(
            id = "exact_alarm",
            title = "Разрешение на точные будильники",
            body = "В новых версиях Android система может задерживать фоновые сигналы ради экономии батареи. " +
                "Разрешение на точные будильники позволяет PharosCalendar показывать напоминания ровно в назначенную минуту, " +
                "а не с опозданием.",
            keywords = listOf("точный будильник", "будильник", "разрешение", "задержка", "батарея", "вовремя")
        )
    )
)

private fun icsAndBackupSectionEn() = PharosGuideSection(
    id = "ics_backup",
    title = ".ics import/export & encrypted backup",
    summary = "Windows TZIDs, Win-1251 support, all-day safety, and .phvault archives",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "ics_compat",
            title = ".ics compatibility (Windows TZIDs, Win-1251, VALUE=DATE)",
            body = "Import and export standard iCalendar (.ics) files from Settings -> Calendar & data, or share a single event from its detail sheet. " +
                "PharosCalendar maps common Windows time zone names (Windows TZIDs) automatically, decodes legacy Win-1251 Cyrillic files " +
                "without garbled text, and treats VALUE=DATE all-day events as calendar dates so they never shift by a day when you travel " +
                "between time zones.",
            keywords = listOf("ics", "icalendar", "import", "export", "windows", "tzid", "win-1251", "cp1251", "cyrillic", "value=date", "all-day")
        ),
        PharosGuideItem(
            id = "backup_comparison",
            title = "Choosing between .phvault, local folder sync & .ics",
            body = "Use Settings -> Privacy & data for encrypted backups and folder sync.",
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
                        "Encrypted backup copy in a folder you choose on this device",
                        "Encrypted with your passphrase",
                        "Regular offline backups without cloud accounts"
                    ),
                    listOf(
                        ".ics file",
                        "Standard events and tasks for other calendar apps",
                        "Unencrypted (plain file)",
                        "Sharing events or moving from another calendar"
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
    title = "Импорт/экспорт .ics и резервные копии",
    summary = "Windows TZID, поддержка Win-1251, защита дат на весь день и архивы .phvault",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "ics_compat",
            title = "Совместимость с .ics (Windows TZID, Win-1251, VALUE=DATE)",
            body = "Импортируйте и экспортируйте стандартные файлы .ics в «Настройки» -> «Календарь и данные», " +
                "либо отправляйте отдельное событие из его карточки. " +
                "PharosCalendar распознаёт часовые пояса Windows (Windows TZID), корректно читает старые файлы с кириллицей " +
                "в кодировке Win-1251 и хранит события с VALUE=DATE (на весь день) именно как календарные даты, " +
                "поэтому они не сдвигаются на соседний день при смене часового пояса.",
            keywords = listOf("ics", "icalendar", "импорт", "экспорт", "windows", "tzid", "win-1251", "cp1251", "кириллица", "value=date", "весь день")
        ),
        PharosGuideItem(
            id = "backup_comparison",
            title = "Что выбрать: .phvault, локальную папку или .ics",
            body = "Зашифрованные копии и синхронизация с локальной папкой находятся в «Настройки» -> «Приватность и данные».",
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
                        "Файл .ics",
                        "Стандартные события и задачи для других календарей",
                        "Без шифрования (обычный файл)",
                        "Передача событий или импорт из другого приложения"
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
    title = "Privacy & editions",
    summary = "Offline vs standard edition, zero telemetry, and Network log",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "editions",
            title = "Offline edition vs Standard edition",
            body = "The offline edition removes network access completely and disables release checks and cloud sync. " +
                "Local calendars, recurrence rules, Free Slot Finder, reminders, .ics import/export, encrypted .phvault backups, " +
                "and local folder sync work identically in both editions.",
            keywords = listOf("offline", "standard", "edition", "network", "internet", "updates")
        ),
        PharosGuideItem(
            id = "zero_telemetry",
            title = "Zero telemetry & Network log",
            body = "PharosCalendar contains no analytics, no ad modules, no crash trackers, and no background data collection. " +
                "Open Settings -> Privacy & data -> Network log to inspect outbound requests " +
                "(such as optional release checks in the standard edition). " +
                "Log entries never contain passphrases, keys, or event details.",
            keywords = listOf("privacy", "telemetry", "analytics", "ads", "tracking", "network", "log")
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
                "Локальные календари, повторения, поиск свободного времени, напоминания, импорт/экспорт .ics, архивы .phvault " +
                "и локальная папка одинаково работают в обеих версиях.",
            keywords = listOf("офлайн", "стандартная", "версия", "сеть", "интернет", "обновления")
        ),
        PharosGuideItem(
            id = "zero_telemetry",
            title = "Без телеметрии и с журналом сети",
            body = "В PharosCalendar нет аналитики, рекламных модулей, трекеров и скрытого сбора данных. " +
                "В «Настройки» -> «Приватность и данные» -> «Журнал сети» можно проверить исходящие запросы " +
                "(например, проверку релизов в стандартной версии). Пароли, ключи и содержание событий в журнал не попадают.",
            keywords = listOf("приватность", "телеметрия", "аналитика", "реклама", "трекеры", "журнал", "сеть")
        )
    )
)
