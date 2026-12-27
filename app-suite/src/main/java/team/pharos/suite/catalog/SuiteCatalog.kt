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
        summaryEn = "Companion hub for installing, inspecting, and updating Pharos Suite apps from verified GitHub releases.",
        summaryRu = "Утилита для установки, проверки и обновления приложений Pharos Suite из проверенных релизов GitHub.",
        highlightsEn = listOf(
            "Detects installed editions and verifies release signatures",
            "Checks public GitHub releases without accounts or telemetry",
            "Downloads and hands off APKs after SHA-256 verification",
        ),
        highlightsRu = listOf(
            "Определяет установленные редакции и проверяет подписи релизов",
            "Проверяет публичные релизы GitHub без аккаунтов и телеметрии",
            "Загружает и передаёт APK только после проверки SHA-256",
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
            "Safe Rust parsers and an ephemeral zero-import Wasm sandbox",
            "Runs in an isolatedProcess with zero permissions and no network access",
            "Default safe viewer for MMS and files from PharosMessages, PharosFiles, and PharosNotes",
        ),
        highlightsRu = listOf(
            "Безопасные парсеры на Rust и эфемерная Wasm-песочница без импортов",
            "Работает в isolatedProcess без разрешений и доступа в сеть",
            "Безопасный просмотрщик для MMS и файлов из PharosMessages, PharosFiles и PharosNotes",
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
            summaryEn = "Address book with transliteration, vCard, QR & opt-in sync.",
            summaryRu = "Адресная книга с транслитерацией, vCard, QR и E2EE-синком.",
            highlightsEn = listOf(
                "RU/EN search, duplicate clustering, and cleanup queue",
                "UTF-8 vCard import/export, QR sharing, and SIM import",
                "Birthday sync, home widgets, and PHAR02 encrypted vault",
            ),
            highlightsRu = listOf(
                "Поиск RU/EN, группировка дубликатов и очередь очистки",
                "Импорт/экспорт UTF-8 vCard, QR-обмен и импорт с SIM",
                "Синхронизация дней рождения, виджеты и хранилище PHAR02",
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
            summaryEn = "T9 dialer, call screening; recording is off by default.",
            summaryRu = "T9-звонилка, фильтр вызовов; запись выкл. по умолчанию.",
            highlightsEn = listOf(
                "Cyrillic/Latin T9 keypad, speed dial, and call history",
                "Local blocklist and incoming call screening service",
                "Opt-in call recording with encrypted vault (off by default, subject to consent laws)",
            ),
            highlightsRu = listOf(
                "Клавиатура T9 (RU/EN), быстрый набор и журнал вызовов",
                "Локальный чёрный список и фильтрация входящих звонков",
                "Добровольная запись звонков в шифрованном хранилище (выключена по умолчанию, с соблюдением законов о согласии)",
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
            summaryEn = "SMS/MMS, Dual-SIM, OTP codes and offline link checks.",
            summaryRu = "SMS/MMS, Dual-SIM, OTP-коды и офлайн-проверка ссылок.",
            highlightsEn = listOf(
                "Dual-SIM support and lock-screen notification redaction",
                "On-device OTP extraction and offline link inspector",
                "GSM-7/UCS-2 segment counter and local spam rules",
            ),
            highlightsRu = listOf(
                "Поддержка Dual-SIM и скрытие текста на экране блокировки",
                "Локальное извлечение OTP-кодов и офлайн-инспектор ссылок",
                "Счётчик сегментов GSM-7/UCS-2 и локальные правила спама",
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
            summaryEn = "Agenda, month, time grid, heatmap and .ics planner.",
            summaryRu = "Повестка, месяц, сетка, тепловая карта и .ics.",
            highlightsEn = listOf(
                "Agenda, month, time grid, and year heatmap views",
                "RFC 5545 (.ics) import/export and recurrence engine",
                "Free-slot finder, RU/EN quick entry, and home widgets",
            ),
            highlightsRu = listOf(
                "Повестка, месяц, временная сетка и годовая тепловая карта",
                "Импорт/экспорт RFC 5545 (.ics) и повторяющиеся события",
                "Поиск свободных окон, ввод RU/EN и виджеты на экран",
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
            summaryEn = "Markdown, FTS4 search, link graph and voice memos.",
            summaryRu = "Markdown, FTS4, граф с цветными связями и диктофон.",
            highlightsEn = listOf(
                "Room FTS4 search, Markdown blocks, and revision history",
                "Wikilinks, backlinks, and configurable link graph",
                "Locked notes, sketches, voice memos, and Markdown/HTML/PDF export",
            ),
            highlightsRu = listOf(
                "Поиск Room FTS4, Markdown-блоки и история ревизий",
                "Вики-ссылки, обратные ссылки и настраиваемый граф связей",
                "Закрытые заметки, наброски, аудиозаметки и экспорт Markdown/HTML/PDF",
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
            summaryEn = "Alarms, world clock, multiple timers and stopwatch.",
            summaryRu = "Будильники, мировое время, таймеры и секундомер.",
            highlightsEn = listOf(
                "Weekday alarms, crescendo volume, and dismiss tasks",
                "Automatic alarm rescheduling after device reboot",
                "World clock, multiple timers, and stopwatch",
            ),
            highlightsRu = listOf(
                "Будильники по дням, нарастание громкости и задачи выключения",
                "Автовосстановление будильников после перезагрузки",
                "Мировое время, параллельные таймеры и секундомер",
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
            summaryEn = "Files, .phvault archives & SFTP/FTPS/SMB (Standard).",
            summaryRu = "Файлы, архивы .phvault, SFTP/FTPS/SMB (в Standard).",
            highlightsEn = listOf(
                "Multi-tab browsing, search, and path-safe ZIP/TAR archives",
                "Encrypted .phvault inspection and SHA-256/SHA-512 checksums",
                "Standard edition adds SFTP, FTPS, FTP, WebDAV, and SMB",
            ),
            highlightsRu = listOf(
                "Вкладки, поиск и безопасные архивы ZIP/TAR",
                "Просмотр контейнеров .phvault и суммы SHA-256/SHA-512",
                "В standard доступны SFTP, FTPS, FTP, WebDAV и SMB",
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
