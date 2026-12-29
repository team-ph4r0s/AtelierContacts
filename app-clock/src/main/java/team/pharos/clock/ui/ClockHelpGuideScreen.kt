package team.pharos.clock.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import java.util.Locale
import team.pharos.design.components.PharosCalloutTone
import team.pharos.design.components.PharosGuideCallout
import team.pharos.design.components.PharosGuideItem
import team.pharos.design.components.PharosGuideSection
import team.pharos.design.components.PharosGuideTable
import team.pharos.design.components.PharosHelpGuideScreen

internal const val HELP_TECHNICAL_DETAILS_SECTION_ID = "technical_details"

internal fun clockHelpIsRussianLocale(locale: Locale = Locale.getDefault()): Boolean =
    locale.language.equals("ru", ignoreCase = true)

internal fun clockHelpScreenTitle(isRu: Boolean): String =
    if (isRu) "Справка и руководство" else "Help & guide"

internal fun buildClockGuideSections(isRu: Boolean): List<PharosGuideSection> =
    if (isRu) buildRussianClockGuideSections() else buildEnglishClockGuideSections()

@Composable
fun ClockHelpGuideScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val configuration = LocalConfiguration.current
    val locale = if (configuration.locales.isEmpty) {
        Locale.getDefault()
    } else {
        configuration.locales[0]
    }
    val isRu = clockHelpIsRussianLocale(locale)
    val sections = remember(isRu) {
        buildClockGuideSections(isRu)
    }

    PharosHelpGuideScreen(
        title = clockHelpScreenTitle(isRu),
        subtitle = "PharosClock",
        sections = sections,
        onBack = onBack,
        modifier = modifier
    )
}

internal fun buildEnglishClockGuideSections(): List<PharosGuideSection> = listOf(
    alarmsAndRingingSectionEn(),
    worldClockSectionEn(),
    timersAndPresetsSectionEn(),
    stopwatchAndLapsSectionEn(),
    backupAndPrivacySectionEn(),
    technicalDetailsSectionEn()
)

internal fun buildRussianClockGuideSections(): List<PharosGuideSection> = listOf(
    alarmsAndRingingSectionRu(),
    worldClockSectionRu(),
    timersAndPresetsSectionRu(),
    stopwatchAndLapsSectionRu(),
    backupAndPrivacySectionRu(),
    technicalDetailsSectionRu()
)

private fun alarmsAndRingingSectionEn() = PharosGuideSection(
    id = "alarms_ringing",
    title = "Alarms",
    summary = "Schedules, gradual volume, dismissal checks, full-screen ringing, and on-time alerts",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "alarm_basics",
            title = "Creating, repeating & skipping alarms",
            body = "On the Alarms tab, tap Add alarm or + to set a one-time alarm or repeat it every day, on weekdays, on weekends, or on chosen days. " +
                "Each alarm can have its own label, sound, vibration toggle, gradual volume fade-in, and snooze length. " +
                "Tap Skip next on an active repeating alarm to silence only the next ring — with an instant Undo option. " +
                "You can also create a linked PharosCalendar event or PharosNotes note from an alarm menu or editor.",
            keywords = listOf(
                "alarm", "repeat", "weekdays", "weekends", "everyday", "once", "skip", "undo",
                "snooze", "ringtone", "sound", "vibration", "vibrate", "gradual volume", "label"
            )
        ),
        PharosGuideItem(
            id = "dismiss_challenges",
            title = "Full-screen ringing & dismissal checks",
            body = "When an alarm rings, PharosClock wakes the screen with a full-screen view so you can snooze or turn it off right from the lock screen. " +
                "Private alarm labels stay hidden on lock-screen notifications until you unlock your phone. " +
                "Pick a dismissal check per alarm, and tap Test challenge to try math difficulty or review shake dismissal ahead of time.",
            keywords = listOf(
                "ringing", "full screen", "lock screen", "dismiss", "challenge", "math",
                "easy", "medium", "hard", "shake", "snooze", "test challenge", "wake up"
            ),
            table = PharosGuideTable(
                headers = listOf("Mode", "How it stops & best for"),
                rows = listOf(
                    listOf("Standard", "One tap on Dismiss. Best for everyday reminders and light sleepers."),
                    listOf("Math (easy / medium / hard)", "Solve a quick arithmetic problem. Helps prevent sleepy accidental dismissals."),
                    listOf("Shake", "Shake your phone 5 times to turn off the alarm. Unlocks manual dismiss after 15 s if no motion sensor is available.")
                ),
                caption = "Default snooze length and gradual volume are set in Settings → Alarms & clock."
            )
        ),
        PharosGuideItem(
            id = "exact_alarm_and_reboot",
            title = "On-time alarms & restart safety",
            body = "Recent Android versions may delay background alerts to save battery. " +
                "Allowing exact alarms lets PharosClock ring at the exact minute you chose instead of arriving late during power saving. " +
                "Enabled alarms and active snoozes are restored automatically after phone restarts, app updates, seasonal clock changes, or time zone shifts.",
            keywords = listOf(
                "exact alarm", "permission", "late", "delay", "battery", "reboot",
                "restart", "update", "time zone", "timezone", "reschedule", "reliable"
            ),
            callout = PharosGuideCallout(
                title = "Keep notifications and exact alarms allowed",
                body = "Leave both notifications and exact alarms allowed in system settings so alarms and timers alert you on time even while your phone is asleep.",
                tone = PharosCalloutTone.INFO
            )
        )
    )
)

private fun alarmsAndRingingSectionRu() = PharosGuideSection(
    id = "alarms_ringing",
    title = "Будильники",
    summary = "Расписание, плавная громкость, проверка при выключении, полноэкранный сигнал и точность",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "alarm_basics",
            title = "Создание, повтор и пропуск следующего сигнала",
            body = "На вкладке «Будильники» нажмите «Добавить будильник» или +, чтобы задать одноразовый сигнал или повтор каждый день, по будням, по выходным или в выбранные дни. " +
                "Для каждого будильника настраиваются название, мелодия, вибрация, плавное нарастание громкости и время повтора. " +
                "Кнопка «Пропустить» отключает только ближайшее срабатывание — с возможностью сразу вернуть его. " +
                "Из меню карточки или редактора можно сразу создать событие в PharosCalendar или заметку в PharosNotes.",
            keywords = listOf(
                "будильник", "повтор", "будни", "выходные", "каждый день", "один раз", "пропустить", "отменить",
                "отложить", "мелодия", "звук", "вибрация", "плавная громкость", "название"
            )
        ),
        PharosGuideItem(
            id = "dismiss_challenges",
            title = "Полноэкранный сигнал и способы выключения",
            body = "Когда будильник срабатывает, PharosClock будит экран и открывает полноэкранное окно, чтобы сигнал можно было отложить или выключить без разблокировки. " +
                "На уведомлении экрана блокировки личные названия будильников скрыты, пока телефон заблокирован. " +
                "Выберите способ выключения для каждого будильника и нажмите «Проверить задачу», чтобы заранее оценить сложность примеров или режим встряхивания.",
            keywords = listOf(
                "сигнал", "полный экран", "экран блокировки", "выключение", "задача", "примеры",
                "лёгкие", "средние", "сложные", "встряхнуть", "отложить", "проснуться"
            ),
            table = PharosGuideTable(
                headers = listOf("Режим", "Как выключить и для чего подходит"),
                rows = listOf(
                    listOf("Обычный", "Одно нажатие на «Выключить». Подходит для обычных напоминаний и лёгкого подъёма."),
                    listOf("Примеры (лёгкие / средние / сложные)", "Решить арифметический пример. Защищает от случайного отключения спросонья."),
                    listOf("Встряхнуть", "Встряхнуть телефон 5 раз. Если датчик недоступен, через 15 с откроется ручное выключение.")
                ),
                caption = "Значения по умолчанию для повтора и плавной громкости задаются в «Настройки» → «Будильники и часы»."
            )
        ),
        PharosGuideItem(
            id = "exact_alarm_and_reboot",
            title = "Точные будильники и сохранение после перезагрузки",
            body = "Новые версии Android могут задерживать фоновые сигналы ради экономии батареи. " +
                "Разрешение на точные будильники позволяет PharosClock звенеть ровно в назначенную минуту, не дожидаясь окончания режима энергосбережения. " +
                "Включённые будильники и отложенные сигналы автоматически восстанавливаются после перезагрузки телефона, обновления приложения, перевода часов или смены пояса.",
            keywords = listOf(
                "точный будильник", "разрешение", "опоздание", "задержка", "батарея", "перезагрузка",
                "обновление", "часовой пояс", "время", "восстановление", "надёжность"
            ),
            callout = PharosGuideCallout(
                title = "Проверьте системные разрешения",
                body = "Оставьте включёнными уведомления и точные будильники в настройках Android, чтобы будильники и таймеры срабатывали вовремя даже в спящем режиме.",
                tone = PharosCalloutTone.INFO
            )
        )
    )
)

private fun worldClockSectionEn() = PharosGuideSection(
    id = "world_clock",
    title = "World clock",
    summary = "Compare cities, time differences, day shifts, and future hours completely offline",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "world_clock_basics",
            title = "Cities, time differences & day shifts",
            body = "Switch to World clock at the top of the Alarms tab and tap Add city or + to search cities or time zones without internet access. " +
                "Each card shows the city's current time, the hour difference from your phone, and whether it is Today, Tomorrow, or Yesterday there — including seasonal clock changes built into Android.",
            keywords = listOf(
                "world clock", "city", "time zone", "timezone", "offset",
                "today", "tomorrow", "yesterday", "daylight saving", "clock change", "offline"
            )
        ),
        PharosGuideItem(
            id = "world_clock_time_shift",
            title = "Previewing another hour with Time shift",
            body = "Drag the Time shift slider under your local time to move every city forward or back by up to 12 hours in 15-minute steps. " +
                "This makes it easy to plan calls across time zones offline. Tap Now anytime to jump back to live time.",
            keywords = listOf("time shift", "slider", "preview", "meeting", "call", "compare", "now", "hours")
        )
    )
)

private fun worldClockSectionRu() = PharosGuideSection(
    id = "world_clock",
    title = "Мировое время",
    summary = "Города, разница во времени, сдвиг даты и просмотр будущего времени без интернета",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "world_clock_basics",
            title = "Города, разница во времени и смена даты",
            body = "Переключитесь на «Мировое время» в верхней части вкладки «Будильники» и нажмите «Добавить город» или +, чтобы найти город или часовой пояс без интернета. " +
                "На каждой карточке видно местное время, разницу с вашим поясом и день («Сегодня», «Завтра» или «Вчера») — с учётом сезонного перевода часов из базы Android.",
            keywords = listOf(
                "мировое время", "город", "часовой пояс", "смещение", "разница",
                "сегодня", "завтра", "вчера", "перевод часов", "офлайн"
            )
        ),
        PharosGuideItem(
            id = "world_clock_time_shift",
            title = "Проверка другого часа через «Сдвиг времени»",
            body = "Потяните ползунок «Сдвиг времени» под местным временем, чтобы сдвинуть все города вперёд или назад до 12 часов с шагом 15 минут. " +
                "Так удобно подбирать время созвонов в разных поясах офлайн. Нажмите «Сейчас», чтобы вернуться к текущему времени.",
            keywords = listOf("сдвиг времени", "ползунок", "созвон", "встреча", "сравнить", "сейчас", "часы")
        )
    )
)

private fun timersAndPresetsSectionEn() = PharosGuideSection(
    id = "timers_presets",
    title = "Timers",
    summary = "Parallel countdowns, reusable custom presets, quick +1 min extensions, and background alerts",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "parallel_timers",
            title = "Running several timers at once",
            body = "Open the Timers tab to start quick built-in presets or run multiple timers at the same time — for example, cooking, workouts, and laundry. " +
                "Each timer can be paused, resumed, extended with +1 min, reset to its original length, or removed without affecting the others.",
            keywords = listOf(
                "timer", "multi-timer", "countdown", "parallel", "pause", "resume",
                "add minute", "+1 min", "reset", "cooking", "workout"
            )
        ),
        PharosGuideItem(
            id = "custom_presets",
            title = "Saving your own quick presets",
            body = "Tap Custom to enter any hours, minutes, and seconds with an optional label. " +
                "Turn on Save as preset to pin frequent durations at the top for one-tap launching. " +
                "Saved presets stay on your device and are included in encrypted .phvault backups.",
            keywords = listOf("preset", "custom", "duration", "save", "delete", "label", "quick start")
        ),
        PharosGuideItem(
            id = "background_timer_alerts",
            title = "Background completion alerts",
            body = "Running timers schedule local completion alerts through Android notifications, so you hear when time is up even if you switch apps or close PharosClock. " +
                "While your phone is locked, timer notifications hide custom labels until unlocked.",
            keywords = listOf("background", "closed", "notification", "alert", "finished", "sound", "vibration", "lock screen")
        )
    )
)

private fun timersAndPresetsSectionRu() = PharosGuideSection(
    id = "timers_presets",
    title = "Таймеры",
    summary = "Несколько таймеров одновременно, свои пресеты, продление на +1 мин и фоновые уведомления",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "parallel_timers",
            title = "Несколько таймеров одновременно",
            body = "На вкладке «Таймеры» можно запускать готовые интервалы или сразу несколько обратных отсчётов — например, для готовки, тренировки и стирки. " +
                "Каждый таймер можно поставить на паузу, продолжить, продлить кнопкой +1 мин, сбросить или удалить независимо от остальных.",
            keywords = listOf(
                "таймер", "несколько", "обратный отсчёт", "пауза", "продолжить",
                "+1 мин", "сброс", "готовка", "тренировка"
            )
        ),
        PharosGuideItem(
            id = "custom_presets",
            title = "Свои пресеты для быстрого запуска",
            body = "Нажмите «Свой», задайте часы, минуты, секунды и при желании название. " +
                "Включите «Сохранить как пресет», чтобы частые интервалы всегда были под рукой для запуска в одно касание. " +
                "Пресеты хранятся локально и включаются в зашифрованные резервные копии .phvault.",
            keywords = listOf("пресет", "свой", "длительность", "сохранить", "удалить", "название", "быстрый запуск")
        ),
        PharosGuideItem(
            id = "background_timer_alerts",
            title = "Уведомления о завершении в фоне",
            body = "Активные таймеры планируют локальные уведомления, поэтому сигнал о завершении придёт, даже если вы переключились на другое приложение или закрыли PharosClock. " +
                "На заблокированном экране названия таймеров скрыты до разблокировки.",
            keywords = listOf("фон", "закрыто", "уведомление", "сигнал", "завершён", "звук", "вибрация", "экран блокировки")
        )
    )
)

private fun stopwatchAndLapsSectionEn() = PharosGuideSection(
    id = "stopwatch_laps",
    title = "Stopwatch",
    summary = "Accurate timing, split and total laps, fastest/slowest highlights, and saved sessions",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "stopwatch_usage",
            title = "Recording laps & copying results",
            body = "Open the Stopwatch tab to measure elapsed time accurately even if the system clock changes. " +
                "Tap Lap to record each split alongside the running total. Once you have two or more laps of different lengths, the fastest and slowest splits are highlighted automatically. " +
                "Tap the copy icon to copy the lap table to your clipboard.",
            keywords = listOf("stopwatch", "lap", "split", "total", "fastest", "slowest", "copy", "clipboard", "reset")
        ),
        PharosGuideItem(
            id = "stopwatch_persistence",
            title = "Saved across app switches & restarts",
            body = "Your running or paused stopwatch, elapsed time, and recorded laps are stored locally so you can leave PharosClock or return after a restart without losing your session.",
            keywords = listOf("persist", "save", "background", "restart", "keep", "session")
        )
    )
)

private fun stopwatchAndLapsSectionRu() = PharosGuideSection(
    id = "stopwatch_laps",
    title = "Секундомер",
    summary = "Точный отсчёт, круги, интервалы и общее время, подсветка лучшего и худшего, сохранение сессии",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "stopwatch_usage",
            title = "Запись кругов и копирование результатов",
            body = "Вкладка «Секундомер» точно измеряет время, даже если системные часы изменились. " +
                "Нажимайте «Круг», чтобы записывать каждый интервал вместе с общим временем. Когда записано два и более разных кругов, лучший и худший интервалы подсвечиваются автоматически. " +
                "Кнопка копирования переносит таблицу кругов в буфер обмена.",
            keywords = listOf("секундомер", "круг", "интервал", "всего", "лучший", "худший", "копировать", "буфер", "сброс")
        ),
        PharosGuideItem(
            id = "stopwatch_persistence",
            title = "Сохранение в фоне и после перезапуска",
            body = "Состояние секундомера (запущен или на паузе), прошедшее время и записанные круги сохраняются локально, поэтому замер не пропадёт при сворачивании или повторном открытии приложения.",
            keywords = listOf("сохранение", "фон", "перезапуск", "замер", "восстановление")
        )
    )
)

private fun backupAndPrivacySectionEn() = PharosGuideSection(
    id = "backup_privacy",
    title = "Backup & privacy",
    summary = "Encrypted .phvault backups, local folder sync, screen protection, Offline vs Standard edition, and Network log",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "backup_comparison",
            title = "Encrypted .phvault backups & local folder sync",
            body = "Open Settings → Privacy & data to save or restore your alarms, world clocks, and timer presets using your own passphrase.",
            keywords = listOf("backup", "phvault", "vault", "folder", "sync", "encrypted", "passphrase", "restore", "save"),
            table = PharosGuideTable(
                headers = listOf("Option", "Details"),
                rows = listOf(
                    listOf(
                        ".phvault backup",
                        "Alarms, world clocks, and timer presets protected with your passphrase. Best for private backups and moving to a new phone."
                    ),
                    listOf(
                        "Local folder sync",
                        "Encrypted copy saved in a folder you choose on this device. Best for regular offline copies without cloud accounts."
                    )
                ),
                caption = "Both options protect your data with your passphrase."
            ),
            callout = PharosGuideCallout(
                title = "Forgotten passphrases cannot be recovered",
                body = "PharosClock never stores your backup passphrase and cannot reset it. Keep a copy of your passphrase in a safe place.",
                tone = PharosCalloutTone.CAUTION
            )
        ),
        PharosGuideItem(
            id = "editions_and_telemetry",
            title = "Offline vs Standard edition, screen protection & Network log",
            body = "The Offline edition removes network access completely and turns off release checks and cloud sync. " +
                "Alarms, world clock, timers, stopwatch, .phvault backups, and local folder sync work identically in both editions. " +
                "Screen protection in Settings → Privacy & data hides app previews in Recents and blocks screenshots when enabled. " +
                "PharosClock has no analytics, no ads, no trackers, and no background data collection. " +
                "Open Settings → Privacy & data → Network log to review outbound requests (such as optional release checks in the Standard edition); passphrases, keys, and alarm labels are never logged.",
            keywords = listOf(
                "offline", "standard", "edition", "network", "internet", "updates",
                "privacy", "telemetry", "analytics", "ads", "tracking", "log", "screen protection", "screenshots"
            )
        )
    )
)

private fun backupAndPrivacySectionRu() = PharosGuideSection(
    id = "backup_privacy",
    title = "Копии и приватность",
    summary = "Зашифрованные копии .phvault, локальная папка, защита экрана, офлайн- и стандартная версии и журнал сети",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "backup_comparison",
            title = "Зашифрованные копии .phvault и локальная папка",
            body = "Откройте «Настройки» → «Приватность и данные», чтобы сохранить или восстановить будильники, мировое время и пресеты таймеров с помощью вашей парольной фразы.",
            keywords = listOf("резервная копия", "phvault", "архив", "папка", "синхронизация", "шифрование", "пароль", "сохранить", "восстановление"),
            table = PharosGuideTable(
                headers = listOf("Способ", "Описание"),
                rows = listOf(
                    listOf(
                        "Копия .phvault",
                        "Будильники, мировое время и пресеты таймеров под защитой вашей парольной фразы. Подходит для приватных копий и переезда на новый телефон."
                    ),
                    listOf(
                        "Локальная папка",
                        "Зашифрованная копия в выбранной папке на устройстве. Подходит для регулярных офлайн-копий без облачных аккаунтов."
                    )
                ),
                caption = "Оба способа шифруют данные вашей парольной фразой."
            ),
            callout = PharosGuideCallout(
                title = "Забытую парольную фразу нельзя восстановить",
                body = "PharosClock не хранит пароли от копий и не имеет кнопки сброса. Сохраните парольную фразу в надёжном месте.",
                tone = PharosCalloutTone.CAUTION
            )
        ),
        PharosGuideItem(
            id = "editions_and_telemetry",
            title = "Офлайн- и стандартная версии, защита экрана и журнал сети",
            body = "Офлайн-версия полностью лишена доступа к сети и отключает проверку обновлений и облачную синхронизацию. " +
                "Будильники, мировое время, таймеры, секундомер, копии .phvault и локальная папка одинаково работают в обеих версиях. " +
                "Защита экрана в «Настройки» → «Приватность и данные» скрывает превью приложения в списке недавних и запрещает снимки экрана. " +
                "В PharosClock нет аналитики, рекламы, трекеров и скрытого сбора данных. " +
                "В «Настройки» → «Приватность и данные» → «Журнал сети» можно проверить исходящие запросы (например, проверку релизов в стандартной версии) — пароли, ключи и названия будильников в журнал не попадают.",
            keywords = listOf(
                "офлайн", "стандартная", "версия", "сеть", "интернет", "обновления",
                "приватность", "телеметрия", "аналитика", "реклама", "трекеры", "журнал", "защита экрана", "скриншоты"
            )
        )
    )
)

private fun technicalDetailsSectionEn() = PharosGuideSection(
    id = HELP_TECHNICAL_DETAILS_SECTION_ID,
    title = "Technical details",
    summary = "Android permissions, notification & PendingIntent flags, boot rescheduling, and backup cryptography",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "tech_notifications_and_alarms",
            title = "Lock-screen privacy, PendingIntent & alarm scheduling APIs",
            body = "Ringing alarm and timer completion notifications apply NotificationCompat.VISIBILITY_PRIVATE with a redacted publicVersion " +
                "so custom labels remain hidden on the lock screen. Every alarm, snooze, ringing-service, and timer intent enforces PendingIntent.FLAG_IMMUTABLE. " +
                "On Android 12+, PharosClock checks AlarmManager.canScheduleExactAlarms() for user-granted SCHEDULE_EXACT_ALARM, " +
                "using setAlarmClock() for alarms and setExactAndAllowWhileIdle() for timers, with a safe fallback to setAndAllowWhileIdle(). " +
                "On Android 13+, POST_NOTIFICATIONS is requested for ringing and background timer alerts.",
            keywords = listOf(
                "VISIBILITY_PRIVATE", "publicVersion", "FLAG_IMMUTABLE", "PendingIntent",
                "SCHEDULE_EXACT_ALARM", "canScheduleExactAlarms", "setAlarmClock",
                "setExactAndAllowWhileIdle", "setAndAllowWhileIdle", "POST_NOTIFICATIONS", "NotificationCompat"
            )
        ),
        PharosGuideItem(
            id = "tech_reboot_and_manifest",
            title = "Boot rescheduling, monotonic timers & manifest guards",
            body = "ClockBootReceiver listens for ACTION_BOOT_COMPLETED, MY_PACKAGE_REPLACED, TIMEZONE_CHANGED, TIME_SET, and " +
                "SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED to reschedule enabled alarms, persisted snoozes, and active timers. " +
                "Running countdowns and the stopwatch track elapsed intervals via SystemClock.elapsedRealtime() so wall-clock adjustments do not skew timing. " +
                "Android Auto Backup and automatic device transfers are disabled (android:allowBackup=\"false\"), cleartext HTTP is blocked " +
                "(android:usesCleartextTraffic=\"false\"), screen protection applies WindowManager.LayoutParams.FLAG_SECURE, and the Offline flavor strips " +
                "INTERNET and ACCESS_NETWORK_STATE in its manifest.",
            keywords = listOf(
                "ACTION_BOOT_COMPLETED", "MY_PACKAGE_REPLACED", "TIMEZONE_CHANGED", "TIME_SET",
                "elapsedRealtime", "SystemClock", "allowBackup", "usesCleartextTraffic",
                "FLAG_SECURE", "INTERNET", "ACCESS_NETWORK_STATE", "manifest"
            )
        ),
        PharosGuideItem(
            id = "tech_vault_crypto",
            title = "Encrypted .phvault format & key derivation",
            body = "Encrypted backups and local folder sync copies wrap canonical PHCLK1 snapshots inside the authenticated PHAR02 container " +
                "encrypted with AES-256-GCM (AEAD) and PBKDF2-HMAC-SHA256 key derivation (600,000 iterations by default) from your passphrase. " +
                "Temporary passphrase character arrays are zeroized in memory immediately after encryption, decryption, or sync.",
            keywords = listOf("PHAR02", "PHCLK1", "AES-256-GCM", "AEAD", "PBKDF2", "HMAC", "SHA256", "cryptography", "zeroize")
        )
    )
)

private fun technicalDetailsSectionRu() = PharosGuideSection(
    id = HELP_TECHNICAL_DETAILS_SECTION_ID,
    title = "Технические подробности",
    summary = "Разрешения Android, флаги уведомлений и PendingIntent, восстановление после перезагрузки и шифрование копий",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "tech_notifications_and_alarms",
            title = "Приватность уведомлений, PendingIntent и планирование сигналов",
            body = "Уведомления сработавших будильников и завершённых таймеров всегда задают NotificationCompat.VISIBILITY_PRIVATE и обезличенную publicVersion, " +
                "чтобы личные названия не отображались на экране блокировки. Все намерения будильников, повторов, сервиса звонка и таймеров используют PendingIntent.FLAG_IMMUTABLE. " +
                "На Android 12+ приложение проверяет AlarmManager.canScheduleExactAlarms() для разрешения SCHEDULE_EXACT_ALARM, " +
                "планирует будильники через setAlarmClock(), а таймеры — через setExactAndAllowWhileIdle() с безопасным переходом на setAndAllowWhileIdle(). " +
                "На Android 13+ запрашивается разрешение POST_NOTIFICATIONS для показа сигналов и уведомлений таймеров.",
            keywords = listOf(
                "VISIBILITY_PRIVATE", "publicVersion", "FLAG_IMMUTABLE", "PendingIntent",
                "SCHEDULE_EXACT_ALARM", "canScheduleExactAlarms", "setAlarmClock",
                "setExactAndAllowWhileIdle", "setAndAllowWhileIdle", "POST_NOTIFICATIONS", "NotificationCompat"
            )
        ),
        PharosGuideItem(
            id = "tech_reboot_and_manifest",
            title = "Перепланирование после загрузки, монотонный отсчёт и манифест",
            body = "Приёмник ClockBootReceiver обрабатывает ACTION_BOOT_COMPLETED, MY_PACKAGE_REPLACED, TIMEZONE_CHANGED, TIME_SET и " +
                "SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED, автоматически восстанавливая будильники, отложенные сигналы и активные таймеры. " +
                "Активные таймеры и секундомер измеряют интервалы по SystemClock.elapsedRealtime(), поэтому ручная смена системного времени не сбивает отсчёт. " +
                "Облачное копирование Android отключено (android:allowBackup=\"false\"), незашифрованный трафик запрещён " +
                "(android:usesCleartextTraffic=\"false\"), защита экрана применяет WindowManager.LayoutParams.FLAG_SECURE, а офлайн-сборка удаляет " +
                "INTERNET и ACCESS_NETWORK_STATE из манифеста.",
            keywords = listOf(
                "ACTION_BOOT_COMPLETED", "MY_PACKAGE_REPLACED", "TIMEZONE_CHANGED", "TIME_SET",
                "elapsedRealtime", "SystemClock", "allowBackup", "usesCleartextTraffic",
                "FLAG_SECURE", "INTERNET", "ACCESS_NETWORK_STATE", "манифест"
            )
        ),
        PharosGuideItem(
            id = "tech_vault_crypto",
            title = "Формат зашифрованных копий .phvault и вывод ключей",
            body = "Зашифрованные резервные копии и локальная синхронизация упаковывают канонический снимок PHCLK1 в аутентифицированный контейнер PHAR02 " +
                "с шифрованием AES-256-GCM (AEAD) и выводом ключа из парольной фразы по PBKDF2-HMAC-SHA256 (по умолчанию 600 000 итераций). " +
                "Временные символьные буферы парольной фразы обнуляются в памяти сразу после шифрования, расшифровки или синхронизации.",
            keywords = listOf("PHAR02", "PHCLK1", "AES-256-GCM", "AEAD", "PBKDF2", "HMAC", "SHA256", "криптография", "обнуление")
        )
    )
)
