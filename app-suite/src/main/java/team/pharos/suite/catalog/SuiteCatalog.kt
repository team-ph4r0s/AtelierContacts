package team.pharos.suite.catalog

import team.pharos.suite.R
import team.pharos.sync.update.GitHubReleaseAsset
import team.pharos.sync.update.GitHubReleaseInfo

const val OFFICIAL_CERT_SHA256 =
    "c7101f23d62375f73fdbcce818c8d06b0edc7cb773cb58a3b1dcb4e73c923aed"

const val OFFICIAL_CERT_SHA256_FORMATTED =
    "C7:10:1F:23:D6:23:75:F7:3F:DB:CC:E8:18:C8:D0:6B:0E:DC:7C:B7:73:CB:58:A3:B1:DC:B4:E7:3C:92:3A:ED"

const val ARCA_OFFICIAL_CERT_SHA256 =
    "3b3b819dea6a02ffdea05ac7ce53df9b2bdf004dac3082c048557383cfaf737e"

const val ARCA_OFFICIAL_CERT_SHA256_FORMATTED =
    "3B:3B:81:9D:EA:6A:02:FF:DE:A0:5A:C7:CE:53:DF:9B:2B:DF:00:4D:AC:30:82:C0:48:55:73:83:CF:AF:73:7E"

const val ARCA_PACKAGE_ID = "org.arca.viewer"

const val GITHUB_ORG = "team-ph4r0s"

private const val SHA256SUMS_FILE_NAME = "SHA256SUMS.txt"
private val ARCA_APK_ASSET_REGEX = Regex("^arca-[0-9]+\\.[0-9]+\\.[0-9]+\\.apk$", RegexOption.IGNORE_CASE)

enum class AppEdition {
    OFFLINE,
    STANDARD,
}

data class SuiteAppEntry(
    val id: String,
    val shortName: String,
    val repoName: String,
    val packageId: String,
    val displayName: String,
    val accentHex: Long,
    val iconResId: Int,
    val supportsOfflineEdition: Boolean,
    val summaryEn: String,
    val summaryRu: String,
    val highlightsEn: List<String>,
    val highlightsRu: List<String>,
    val supportsStandardEdition: Boolean = true,
    val pinnedCertSha256: String = OFFICIAL_CERT_SHA256,
    val pinnedCertSha256Formatted: String = OFFICIAL_CERT_SHA256_FORMATTED,
) {
    val isOfflineOnly: Boolean
        get() = supportsOfflineEdition && !supportsStandardEdition

    fun normalizeEdition(edition: AppEdition): AppEdition = when {
        !supportsOfflineEdition -> AppEdition.STANDARD
        !supportsStandardEdition -> AppEdition.OFFLINE
        else -> edition
    }

    fun apkFileName(edition: AppEdition): String =
        "app-$shortName-${if (edition == AppEdition.OFFLINE) "offline" else "standard"}-release.apk"

    fun resolveApkAsset(release: GitHubReleaseInfo, edition: AppEdition): GitHubReleaseAsset? {
        if (edition == AppEdition.OFFLINE && !supportsOfflineEdition) return null
        if (edition == AppEdition.STANDARD && !supportsStandardEdition) return null
        return if (id == SuiteCatalog.ARCA_ID) {
            if (edition != AppEdition.OFFLINE) return null
            release.assets.firstOrNull { asset -> ARCA_APK_ASSET_REGEX.matches(asset.name) }
        } else {
            val expectedName = apkFileName(edition)
            release.assets.firstOrNull { asset -> asset.name.equals(expectedName, ignoreCase = true) }
        }
    }

    fun resolveChecksumsAsset(
        release: GitHubReleaseInfo,
        apkAsset: GitHubReleaseAsset?,
    ): GitHubReleaseAsset? {
        val sumsAsset = release.assets.firstOrNull { asset ->
            asset.name.equals(SHA256SUMS_FILE_NAME, ignoreCase = true)
        }
        if (sumsAsset != null) return sumsAsset
        if (apkAsset != null) {
            val perFileName = "${apkAsset.name}.sha256"
            return release.assets.firstOrNull { asset ->
                asset.name.equals(perFileName, ignoreCase = true)
            }
        }
        return null
    }

    fun repoUrl(): String = "https://github.com/$GITHUB_ORG/$repoName"

    fun releasesUrl(): String = "https://github.com/$GITHUB_ORG/$repoName/releases"
}

object SuiteCatalog {
    const val ARCA_ID = "arca"

    val HUB: SuiteAppEntry = SuiteAppEntry(
        id = "suite",
        shortName = "suite",
        repoName = "PharosSuite",
        packageId = "team.pharos.suite",
        displayName = "Pharos Suite",
        accentHex = 0xFF0F4C81,
        iconResId = R.mipmap.ic_launcher,
        supportsOfflineEdition = false,
        summaryEn = "Companion hub for installing, inspecting, and updating Pharos apps from verified releases.",
        summaryRu = "Каталог для установки, проверки и обновления приложений Pharos из проверенных релизов.",
        highlightsEn = listOf(
            "Detects installed editions and verifies release signatures",
            "Checks public GitHub releases without accounts or telemetry",
            "Verifies file integrity and release signature before handing off to Android",
        ),
        highlightsRu = listOf(
            "Определяет установленные редакции и проверяет подписи релизов",
            "Проверяет публичные релизы на GitHub без аккаунтов и телеметрии",
            "Проверяет целостность и подпись файла перед передачей установщику Android",
        ),
    )

    val ARCA: SuiteAppEntry = SuiteAppEntry(
        id = ARCA_ID,
        shortName = "arca",
        repoName = "arca",
        packageId = ARCA_PACKAGE_ID,
        displayName = "Arca",
        accentHex = 0xFF0B6B63,
        iconResId = R.drawable.ic_app_arca,
        supportsOfflineEdition = true,
        supportsStandardEdition = false,
        pinnedCertSha256 = ARCA_OFFICIAL_CERT_SHA256,
        pinnedCertSha256Formatted = ARCA_OFFICIAL_CERT_SHA256_FORMATTED,
        summaryEn = "Isolated offline viewer for attachments and documents with zero permissions.",
        summaryRu = "Изолированный офлайн-просмотрщик вложений и документов без разрешений.",
        highlightsEn = listOf(
            "Opens documents, images, and attachments inside an isolated sandbox",
            "Runs in a separate isolated process with zero permissions and no network access",
            "Default safe viewer for attachments from Pharos Messages, Pharos Files, and Pharos Notes",
        ),
        highlightsRu = listOf(
            "Открывает документы, изображения и вложения в изолированной песочнице",
            "Работает в отдельном изолированном процессе без разрешений и доступа в сеть",
            "Безопасный просмотрщик для вложений из Pharos Messages, Pharos Files и Pharos Notes",
        ),
    )

    val APPS: List<SuiteAppEntry> = listOf(
        SuiteAppEntry(
            id = "contacts",
            shortName = "contacts",
            repoName = "PharosContacts",
            packageId = "team.pharos.contacts",
            displayName = "Pharos Contacts",
            accentHex = 0xFF1D5BD6,
            iconResId = R.drawable.ic_app_contacts,
            supportsOfflineEdition = true,
            summaryEn = "Address book with live device sync, letter-and-number search, and unified transfer.",
            summaryRu = "Адресная книга с живой синхронизацией, поиском по буквам и цифрам и единым переносом.",
            highlightsEn = listOf(
                "Live contact updates, RU/EN transliteration, letter-and-number lookup, and duplicate merge",
                "Unified transfer for vCard files, QR cards, and SIM import",
                "Birthday reminders, home widgets, and encrypted local backup vault",
            ),
            highlightsRu = listOf(
                "Живое обновление контактов, транслитерация RU/EN, поиск по буквам и цифрам и объединение дублей",
                "Единый перенос через vCard, QR-визитки и импорт с SIM",
                "Напоминания о днях рождения, виджеты и зашифрованное локальное хранилище",
            ),
        ),
        SuiteAppEntry(
            id = "dialer",
            shortName = "dialer",
            repoName = "PharosDialer",
            packageId = "team.pharos.dialer",
            displayName = "Pharos Dialer",
            accentHex = 0xFF0B7550,
            iconResId = R.drawable.ic_app_dialer,
            supportsOfflineEdition = true,
            summaryEn = "Phone dialer with letter-and-number search, live call log, and call screening; recording is off by default.",
            summaryRu = "Звонилка с поиском по буквам и цифрам, живым журналом и фильтром вызовов; запись выключена по умолчанию.",
            highlightsEn = listOf(
                "RU/EN letter-and-number keypad, speed dial, and live call log and contact updates",
                "Local blocklist and quiet incoming call screening",
                "Opt-in call recording with honest device tiers and encrypted storage (off by default, subject to consent laws)",
            ),
            highlightsRu = listOf(
                "Клавиатура с поиском по буквам и цифрам (RU/EN), быстрый набор и живое обновление журнала и контактов",
                "Локальный чёрный список и тихая фильтрация входящих вызовов",
                "Добровольная запись звонков с честными уровнями поддержки и шифрованием (выключена по умолчанию, с соблюдением законов о согласии)",
            ),
        ),
        SuiteAppEntry(
            id = "messages",
            shortName = "messages",
            repoName = "PharosMessages",
            packageId = "team.pharos.messages",
            displayName = "Pharos Messages",
            accentHex = 0xFF2563EB,
            iconResId = R.drawable.ic_app_messages,
            supportsOfflineEdition = true,
            summaryEn = "Private SMS and MMS with live incoming updates, +7/8 duplicate merging, and offline link checks.",
            summaryRu = "Приватные SMS и MMS с живым приёмом, объединением дублей +7/8 и офлайн-проверкой ссылок.",
            highlightsEn = listOf(
                "Live incoming SMS updates, Dual-SIM threads, and +7/8 duplicate number merging",
                "On-device one-time code extraction and offline link safety checks",
                "Lock-screen text redaction, message segment counter, and local spam rules",
            ),
            highlightsRu = listOf(
                "Живой приём входящих SMS, ветки Dual-SIM и объединение дублей +7/8",
                "Локальное извлечение одноразовых кодов и офлайн-проверка ссылок",
                "Скрытие текста на экране блокировки, счётчик сегментов и локальные правила спама",
            ),
        ),
        SuiteAppEntry(
            id = "calendar",
            shortName = "calendar",
            repoName = "PharosCalendar",
            packageId = "team.pharos.calendar",
            displayName = "Pharos Calendar",
            accentHex = 0xFF0B7A8C,
            iconResId = R.drawable.ic_app_calendar,
            supportsOfflineEdition = true,
            summaryEn = "Offline planner with live calendar updates, .ics transfer, reminders, and widgets.",
            summaryRu = "Офлайн-календарь с живым обновлением, обменом .ics, напоминаниями и виджетами.",
            highlightsEn = listOf(
                "Agenda, month, time grid, and year heatmap views with live event updates",
                "Reliable .ics calendar import/export and recurring event schedules",
                "On-time reminders, RU/EN quick entry, free-slot finder, and home widgets",
            ),
            highlightsRu = listOf(
                "Повестка, месяц, временная сетка и тепловая карта года с живым обновлением",
                "Импорт и экспорт календарей .ics и гибкое расписание повторений",
                "Надёжные напоминания, быстрый ввод RU/EN, поиск окон и виджеты на экран",
            ),
        ),
        SuiteAppEntry(
            id = "notes",
            shortName = "notes",
            repoName = "PharosNotes",
            packageId = "team.pharos.notes",
            displayName = "Pharos Notes",
            accentHex = 0xFF9C580C,
            iconResId = R.drawable.ic_app_notes,
            supportsOfflineEdition = true,
            summaryEn = "Formatted notes with reminders, widgets, paper styles, and offline text recognition from photos.",
            summaryRu = "Заметки с форматированием текста, напоминаниями, виджетами и распознаванием текста с фото без интернета.",
            highlightsEn = listOf(
                "Instant full-text search, drag-and-drop checklists, paper styles, and link graph",
                "Scheduled reminders, home widgets, voice memos, and offline text recognition from photos",
                "Locked notes, sketches, revision history, and formatted text, HTML, or PDF export",
            ),
            highlightsRu = listOf(
                "Мгновенный полнотекстовый поиск, списки с перетаскиванием, стили бумаги и граф связей",
                "Напоминания, виджеты на экран, диктофон и распознавание текста с фото без интернета",
                "Закрытые заметки, наброски, история версий и экспорт в текст, HTML и PDF",
            ),
        ),
        SuiteAppEntry(
            id = "clock",
            shortName = "clock",
            repoName = "PharosClock",
            packageId = "team.pharos.clock",
            displayName = "Pharos Clock",
            accentHex = 0xFF3B4FD8,
            iconResId = R.drawable.ic_app_clock,
            supportsOfflineEdition = true,
            summaryEn = "Alarms, world clock with time scrubber, multiple timers, and stopwatch.",
            summaryRu = "Будильники, мировое время с ползунком времени, несколько таймеров и секундомер.",
            highlightsEn = listOf(
                "Weekday alarms, gradual volume ramp, and dismiss challenges",
                "World clock with interactive time scrubber and automatic reboot recovery",
                "Multiple parallel timers and lap-tracking stopwatch",
            ),
            highlightsRu = listOf(
                "Будильники по дням недели, плавное нарастание громкости и задачи выключения",
                "Мировое время с ползунком времени и восстановлением после перезагрузки",
                "Несколько параллельных таймеров и секундомер с кругами",
            ),
        ),
        SuiteAppEntry(
            id = "files",
            shortName = "files",
            repoName = "PharosFiles",
            packageId = "team.pharos.files",
            displayName = "Pharos Files",
            accentHex = 0xFF334155,
            iconResId = R.drawable.ic_app_files,
            supportsOfflineEdition = true,
            summaryEn = "File manager with live encrypted vaults, SD and USB OTG storage, and Trash.",
            summaryRu = "Файловый менеджер с живыми шифрованными хранилищами, поддержкой SD и USB OTG и корзиной.",
            highlightsEn = listOf(
                "Multi-tab browsing, SD card and USB OTG support, Trash recovery, and safe ZIP/TAR archives",
                "Live encrypted .phvault vaults and file checksum verification",
                "Standard edition adds SFTP, FTPS, FTP, WebDAV, and SMB network access",
            ),
            highlightsRu = listOf(
                "Вкладки, поддержка SD-карт и USB OTG, восстановление из корзины и безопасные архивы ZIP/TAR",
                "Живые шифрованные хранилища .phvault и проверка контрольных сумм файлов",
                "В редакции Standard доступны сетевые протоколы SFTP, FTPS, FTP, WebDAV и SMB",
            ),
        ),
        ARCA,
    )

    val ALL_WITH_HUB: List<SuiteAppEntry> = listOf(HUB) + APPS

    private val byIdMap: Map<String, SuiteAppEntry> = ALL_WITH_HUB.associateBy { it.id }
    private val byRepoNameMap: Map<String, SuiteAppEntry> = ALL_WITH_HUB.associateBy { it.repoName }
    private val byPackageIdMap: Map<String, SuiteAppEntry> = ALL_WITH_HUB.associateBy { it.packageId }

    fun byId(id: String): SuiteAppEntry? = byIdMap[id]

    fun byRepoName(repoName: String): SuiteAppEntry? = byRepoNameMap[repoName]

    fun byPackageId(packageId: String): SuiteAppEntry? = byPackageIdMap[packageId]
}

internal fun SuiteAppEntry.localizedSummary(isRu: Boolean): String =
    if (isRu) summaryRu else summaryEn

internal fun SuiteAppEntry.localizedHighlights(isRu: Boolean): List<String> =
    if (isRu) highlightsRu else highlightsEn
