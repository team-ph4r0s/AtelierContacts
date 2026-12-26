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

@Composable
fun ClockHelpGuideScreen(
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
        if (isRu) buildRussianClockGuideSections() else buildEnglishClockGuideSections()
    }

    PharosHelpGuideScreen(
        title = if (isRu) "Справка и руководство" else "Help & guide",
        subtitle = "PharosClock",
        sections = sections,
        onBack = onBack,
        modifier = modifier
    )
}

private fun buildEnglishClockGuideSections(): List<PharosGuideSection> = listOf(
    alarmsAndRingingSectionEn(),
    timersAndPresetsSectionEn(),
    stopwatchAndLapsSectionEn(),
    worldClockSectionEn(),
    backupAndPrivacySectionEn()
)

private fun buildRussianClockGuideSections(): List<PharosGuideSection> = listOf(
    alarmsAndRingingSectionRu(),
    timersAndPresetsSectionRu(),
    stopwatchAndLapsSectionRu(),
    worldClockSectionRu(),
    backupAndPrivacySectionRu()
)

private fun alarmsAndRingingSectionEn() = PharosGuideSection(
    id = "alarms_ringing",
    title = "Alarms & full-screen ringing",
    summary = "Snooze, dismissal challenges, gradual volume, vibration, ringtone, exact timing, and reboot safety",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "alarm_basics",
            title = "Creating, repeating & skipping alarms",
            body = "Tap + on the Clock -> Alarms tab to add an alarm for one time, every day, weekdays, or any custom set of days. " +
                "Each alarm can have its own label, snooze duration, gradual volume ramp, vibration toggle, and ringtone. " +
                "Use Skip next on an enabled repeating alarm to silence only the upcoming ring — with an instant Undo option.",
            keywords = listOf(
                "alarm", "repeat", "weekdays", "everyday", "once", "skip", "undo",
                "snooze", "ringtone", "sound", "vibration", "vibrate", "gradual volume", "ramp", "label"
            )
        ),
        PharosGuideItem(
            id = "dismiss_challenges",
            title = "Full-screen ringing & dismissal challenges",
            body = "When an alarm fires, PharosClock wakes the screen with a full-screen ringing view so you can snooze or dismiss even when the device is locked. " +
                "Choose a dismissal mode for each alarm to fit how deeply you sleep. " +
                "Use Test math in the alarm editor to preview arithmetic difficulty before relying on it in the morning.",
            keywords = listOf(
                "ringing", "full screen", "lock screen", "dismiss", "challenge", "math",
                "easy", "medium", "hard", "shake", "snooze", "test math", "wake up"
            ),
            table = PharosGuideTable(
                headers = listOf("Mode", "How it stops", "Best for"),
                rows = listOf(
                    listOf("Standard", "One tap on Dismiss", "Regular reminders and light sleepers"),
                    listOf("Math (Easy / Medium / Hard)", "Solve a quick arithmetic problem", "Preventing sleepy accidental dismissals"),
                    listOf("Shake", "Shake the phone to fill the bar", "Getting out of bed without typing")
                ),
                caption = "Snooze duration defaults are set in Settings -> Alarms & clock and can be overridden per alarm."
            )
        ),
        PharosGuideItem(
            id = "exact_alarm_and_reboot",
            title = "Exact-alarm permission & reboot persistence",
            body = "Modern Android versions restrict precise background wakeups to conserve battery. " +
                "Allowing exact-alarm permission ensures your alarms ring at the exact minute you scheduled, rather than arriving late during battery-saving windows. " +
                "Enabled alarms are automatically rescheduled after device reboots, app updates, time zone shifts, or manual clock changes.",
            keywords = listOf(
                "exact alarm", "permission", "late", "delay", "battery", "reboot",
                "restart", "update", "time zone", "timezone", "reschedule", "reliable"
            ),
            callout = PharosGuideCallout(
                title = "Keep notifications & exact alarms allowed",
                body = "Allow both notifications and exact alarms in system settings so ringing screens and alerts appear reliably even when your phone is asleep.",
                tone = PharosCalloutTone.INFO
            )
        )
    )
)

private fun alarmsAndRingingSectionRu() = PharosGuideSection(
    id = "alarms_ringing",
    title = "Будильники и полноэкранный сигнал",
    summary = "Повтор, способы выключения, плавная громкость, вибрация, мелодия, точное время и перезагрузка",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "alarm_basics",
            title = "Создание, повтор и пропуск следующего сигнала",
            body = "Нажмите + во вкладке «Часы» -> «Будильники», чтобы создать одноразовый будильник или повтор каждый день, по будням или по выбранным дням. " +
                "Для каждого будильника настраиваются название, длительность повтора, плавное нарастание громкости, вибрация и мелодия. " +
                "Кнопка «Пропустить» отменяет только ближайшее срабатывание повторяющегося будильника — с возможностью сразу отменить пропуск.",
            keywords = listOf(
                "будильник", "повтор", "будни", "каждый день", "один раз", "пропустить", "отменить",
                "отложить", "мелодия", "звук", "вибрация", "плавная громкость", "название"
            )
        ),
        PharosGuideItem(
            id = "dismiss_challenges",
            title = "Полноэкранный экран и способы выключения",
            body = "При срабатывании будильника PharosClock открывает полноэкранный сигнал, чтобы его можно было отложить или выключить прямо с заблокированного экрана. " +
                "Выберите подходящий способ выключения для каждого будильника. " +
                "Кнопка «Проверить задачу» позволяет заранее попробовать примеры выбранной сложности.",
            keywords = listOf(
                "сигнал", "полный экран", "экран блокировки", "выключение", "задача", "примеры",
                "лёгкие", "средние", "сложные", "встряхнуть", "отложить", "проснуться"
            ),
            table = PharosGuideTable(
                headers = listOf("Режим", "Как выключить", "Для чего подходит"),
                rows = listOf(
                    listOf("Обычный", "Одно нажатие на «Выключить»", "Обычные напоминания и лёгкое пробуждение"),
                    listOf("Примеры (лёгкие / средние / сложные)", "Решить арифметический пример", "Защита от случайного отключения спросонья"),
                    listOf("Встряхнуть", "Энергично встряхнуть телефон", "Проснуться без ввода цифр")
                ),
                caption = "Значения по умолчанию для повтора и плавной громкости задаются в «Настройки» -> «Будильники и часы»."
            )
        ),
        PharosGuideItem(
            id = "exact_alarm_and_reboot",
            title = "Точные будильники и сохранение после перезагрузки",
            body = "Новые версии Android могут задерживать фоновые сигналы ради экономии заряда. " +
                "Разрешение на точные будильники позволяет PharosClock звенеть ровно в назначенную минуту, не дожидаясь окончания режима энергосбережения. " +
                "Включённые будильники автоматически восстанавливаются после перезагрузки телефона, обновления приложения, смены часового пояса или времени.",
            keywords = listOf(
                "точный будильник", "разрешение", "опоздание", "задержка", "батарея", "перезагрузка",
                "обновление", "часовой пояс", "время", "восстановление", "надёжность"
            ),
            callout = PharosGuideCallout(
                title = "Проверьте системные разрешения",
                body = "Оставьте включёнными уведомления и точные будильники в настройках Android, чтобы сигнал срабатывал вовремя даже в спящем режиме.",
                tone = PharosCalloutTone.INFO
            )
        )
    )
)

private fun timersAndPresetsSectionEn() = PharosGuideSection(
    id = "timers_presets",
    title = "Multi-timers & custom presets",
    summary = "Run several countdowns in parallel, save reusable presets, and receive background alerts",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "parallel_timers",
            title = "Multiple countdowns & quick controls",
            body = "Open the Timers tab to start several countdowns at the same time — for example, cooking, workouts, and laundry. " +
                "Each active timer lets you pause, resume, add +1 minute on the fly, reset to its original length, or remove it without affecting the others.",
            keywords = listOf(
                "timer", "multi-timer", "countdown", "parallel", "pause", "resume",
                "add minute", "+1 min", "reset", "cooking", "workout"
            )
        ),
        PharosGuideItem(
            id = "custom_presets",
            title = "Reusable custom presets",
            body = "Tap Custom to enter any hours, minutes, and seconds along with an optional label. " +
                "Turn on Save as preset to keep frequent durations pinned at the top for one-tap launching. " +
                "Saved presets are stored locally and included in encrypted .phvault backups.",
            keywords = listOf("preset", "custom", "duration", "save", "delete", "label", "quick start")
        ),
        PharosGuideItem(
            id = "background_timer_alerts",
            title = "Background completion alerts",
            body = "Running timers schedule completion alerts through Android notifications, so you are notified when a countdown finishes even if you switch apps or close PharosClock.",
            keywords = listOf("background", "closed", "notification", "alert", "finished", "sound", "vibration")
        )
    )
)

private fun timersAndPresetsSectionRu() = PharosGuideSection(
    id = "timers_presets",
    title = "Таймеры и свои пресеты",
    summary = "Несколько таймеров одновременно, сохранённые пресеты и фоновые уведомления",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "parallel_timers",
            title = "Несколько таймеров одновременно",
            body = "Во вкладке «Таймеры» можно запускать сразу несколько обратных отсчётов — например, для готовки, тренировки и стирки. " +
                "Каждый активный таймер можно поставить на паузу, продолжить, продлить кнопкой +1 мин, сбросить или удалить независимо от остальных.",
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
            body = "Активные таймеры планируют системные уведомления, поэтому сигнал о завершении придёт, даже если вы переключились на другое приложение или закрыли PharosClock.",
            keywords = listOf("фон", "закрыто", "уведомление", "сигнал", "завершён", "звук", "вибрация")
        )
    )
)

private fun stopwatchAndLapsSectionEn() = PharosGuideSection(
    id = "stopwatch_laps",
    title = "Stopwatch & laps",
    summary = "Accurate monotonic timing, split/total laps, fastest/slowest highlights, and persistent state",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "stopwatch_usage",
            title = "Recording laps & copying results",
            body = "Use the Stopwatch tab to measure elapsed time accurately even if the system clock changes. " +
                "Tap Lap to record each split along with the total time. When you have multiple laps, the fastest and slowest splits are highlighted automatically. " +
                "Use the copy button to copy your lap table to the clipboard.",
            keywords = listOf("stopwatch", "lap", "split", "total", "fastest", "slowest", "copy", "clipboard", "reset")
        ),
        PharosGuideItem(
            id = "stopwatch_persistence",
            title = "Persistent state across background & restarts",
            body = "Your running or paused stopwatch, elapsed time, and recorded laps are saved locally so you can switch away from PharosClock or return after a restart without losing your session.",
            keywords = listOf("persist", "save", "background", "restart", "keep", "session")
        )
    )
)

private fun stopwatchAndLapsSectionRu() = PharosGuideSection(
    id = "stopwatch_laps",
    title = "Секундомер и круги",
    summary = "Точный отсчёт, интервалы и общее время кругов, подсветка лучшего/худшего и сохранение состояния",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "stopwatch_usage",
            title = "Запись кругов и копирование результатов",
            body = "Вкладка «Секундомер» точно измеряет время независимо от изменения системных часов. " +
                "Нажимайте «Круг», чтобы фиксировать интервал и общее время. При нескольких кругах лучший и худший интервалы подсвечиваются автоматически. " +
                "Кнопка копирования отправляет таблицу кругов в буфер обмена.",
            keywords = listOf("секундомер", "круг", "интервал", "всего", "лучший", "худший", "копировать", "буфер", "сброс")
        ),
        PharosGuideItem(
            id = "stopwatch_persistence",
            title = "Сохранение состояния в фоне и после перезапуска",
            body = "Состояние секундомера (запущен или на паузе), прошедшее время и записанные круги сохраняются локально, поэтому вы не потеряете замер при сворачивании или повторном открытии приложения.",
            keywords = listOf("сохранение", "фон", "перезапуск", "замер", "восстановление")
        )
    )
)

private fun worldClockSectionEn() = PharosGuideSection(
    id = "world_clock",
    title = "World Clock",
    summary = "Compare cities, time zones, UTC offsets, and day differences completely offline",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "world_clock_basics",
            title = "Time zones, UTC offsets & day differences",
            body = "Switch to Clock -> World clock and tap + to search cities or time zone names offline. " +
                "Each card shows the current local time in that city, its offset relative to your device, and whether it is Today, Tomorrow, or Yesterday there — including daylight saving changes built into Android.",
            keywords = listOf(
                "world clock", "city", "time zone", "timezone", "utc", "offset",
                "today", "tomorrow", "yesterday", "dst", "daylight saving", "offline"
            )
        )
    )
)

private fun worldClockSectionRu() = PharosGuideSection(
    id = "world_clock",
    title = "Мировое время",
    summary = "Города, часовые пояса, смещения UTC и разница дат полностью офлайн",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "world_clock_basics",
            title = "Часовые пояса, смещения UTC и разница дат",
            body = "Откройте «Часы» -> «Мировое время» и нажмите +, чтобы найти город или часовой пояс без интернета. " +
                "На каждой карточке видно местное время, разницу с вашим поясом и день («Сегодня», «Завтра» или «Вчера») — с учётом сезонного перевода часов из базы Android.",
            keywords = listOf(
                "мировое время", "город", "часовой пояс", "utc", "смещение",
                "сегодня", "завтра", "вчера", "перевод часов", "офлайн"
            )
        )
    )
)

private fun backupAndPrivacySectionEn() = PharosGuideSection(
    id = "backup_privacy",
    title = "Backup, sync & privacy",
    summary = "Encrypted .phvault backups, local folder sync, offline vs standard editions, zero telemetry & Network log",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "backup_comparison",
            title = "Encrypted .phvault backup & local folder sync",
            body = "Open Settings -> Privacy & data to save or restore your alarms, world clocks, and timer presets using your own passphrase.",
            keywords = listOf("backup", "phvault", "vault", "folder", "sync", "encrypted", "passphrase", "restore", "export"),
            table = PharosGuideTable(
                headers = listOf("Option", "What's included", "Protection", "Best for"),
                rows = listOf(
                    listOf(
                        ".phvault backup",
                        "Alarms, world clocks, and timer presets",
                        "Encrypted with your passphrase",
                        "Private backups and moving to a new phone"
                    ),
                    listOf(
                        "Local folder sync",
                        "Encrypted copy in a folder you choose on this device",
                        "Encrypted with your passphrase",
                        "Regular offline copies without cloud accounts"
                    )
                ),
                caption = "Scroll horizontally to see every column."
            ),
            callout = PharosGuideCallout(
                title = "Forgotten passphrases cannot be recovered",
                body = "PharosClock never stores your backup passphrase and cannot reset it. Keep a copy of your passphrase in a safe place.",
                tone = PharosCalloutTone.CAUTION
            )
        ),
        PharosGuideItem(
            id = "editions_and_telemetry",
            title = "Offline vs Standard edition, zero telemetry & Network log",
            body = "The offline edition removes network access completely and turns off release checks and cloud sync. " +
                "Alarms, timers, stopwatch, world clock, .phvault backups, and local folder sync work identically in both editions. " +
                "PharosClock has no analytics, no ads, no trackers, and no background data collection. " +
                "Open Settings -> Privacy & data -> Network log to review outbound requests (such as optional release checks in the standard edition). " +
                "Log entries never include passphrases, keys, or alarm labels.",
            keywords = listOf(
                "offline", "standard", "edition", "network", "internet", "updates",
                "privacy", "telemetry", "analytics", "ads", "tracking", "log"
            )
        )
    )
)

private fun backupAndPrivacySectionRu() = PharosGuideSection(
    id = "backup_privacy",
    title = "Резервные копии, синхронизация и приватность",
    summary = "Архивы .phvault, локальная папка, офлайн- и стандартная версии, отсутствие телеметрии и журнал сети",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "backup_comparison",
            title = "Зашифрованные архивы .phvault и локальная папка",
            body = "Откройте «Настройки» -> «Приватность и данные», чтобы сохранить или восстановить будильники, мировое время и пресеты таймеров с помощью вашей парольной фразы.",
            keywords = listOf("резервная копия", "phvault", "архив", "папка", "синхронизация", "шифрование", "пароль", "экспорт", "восстановление"),
            table = PharosGuideTable(
                headers = listOf("Способ", "Что входит", "Защита", "Для чего подходит"),
                rows = listOf(
                    listOf(
                        "Архив .phvault",
                        "Будильники, мировое время и пресеты таймеров",
                        "Шифруется вашей парольной фразой",
                        "Приватные копии и переезд на другой телефон"
                    ),
                    listOf(
                        "Локальная папка",
                        "Зашифрованная копия в выбранной папке на устройстве",
                        "Шифруется вашей парольной фразой",
                        "Регулярные офлайн-копии без облачных аккаунтов"
                    )
                ),
                caption = "Прокрутите таблицу в сторону, чтобы увидеть все столбцы."
            ),
            callout = PharosGuideCallout(
                title = "Забытую парольную фразу нельзя восстановить",
                body = "PharosClock не хранит пароли от архивов и не имеет кнопки сброса. Сохраните парольную фразу в надёжном месте.",
                tone = PharosCalloutTone.CAUTION
            )
        ),
        PharosGuideItem(
            id = "editions_and_telemetry",
            title = "Офлайн- и стандартная версии, без телеметрии и журнал сети",
            body = "Офлайн-версия полностью лишена доступа к сети и отключает проверку обновлений и облачную синхронизацию. " +
                "Будильники, таймеры, секундомер, мировое время, архивы .phvault и локальная папка одинаково работают в обеих версиях. " +
                "В PharosClock нет аналитики, рекламы, трекеров и скрытого сбора данных. " +
                "В «Настройки» -> «Приватность и данные» -> «Журнал сети» можно проверить исходящие запросы (например, проверку релизов в стандартной версии). " +
                "Пароли, ключи и названия будильников в журнал не попадают.",
            keywords = listOf(
                "офлайн", "стандартная", "версия", "сеть", "интернет", "обновления",
                "приватность", "телеметрия", "аналитика", "реклама", "трекеры", "журнал"
            )
        )
    )
)
