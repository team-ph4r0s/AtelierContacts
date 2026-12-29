package team.pharos.suite.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import java.util.Locale
import team.pharos.common.SupportLinks
import team.pharos.design.components.PharosCalloutTone
import team.pharos.design.components.PharosGuideCallout
import team.pharos.design.components.PharosGuideCodeExample
import team.pharos.design.components.PharosGuideItem
import team.pharos.design.components.PharosGuideSection
import team.pharos.design.components.PharosGuideTable
import team.pharos.design.components.PharosHelpGuideScreen
import team.pharos.suite.catalog.ARCA_OFFICIAL_CERT_SHA256_FORMATTED
import team.pharos.suite.catalog.OFFICIAL_CERT_SHA256_FORMATTED

internal const val SUITE_HELP_TECHNICAL_DETAILS_SECTION_ID = "technical_details"

internal fun suiteHelpIsRussianLocale(locale: Locale = Locale.getDefault()): Boolean =
    locale.language.equals("ru", ignoreCase = true)

internal fun suiteHelpScreenTitle(isRu: Boolean): String =
    if (isRu) "Справка и руководство" else "Help & guide"

internal fun buildSuiteGuideSections(isRu: Boolean): List<PharosGuideSection> =
    if (isRu) buildRussianSuiteGuideSections() else buildEnglishSuiteGuideSections()

@Composable
fun SuiteHelpGuideScreen(
    isRu: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sections = remember(isRu) {
        buildSuiteGuideSections(isRu)
    }

    PharosHelpGuideScreen(
        title = suiteHelpScreenTitle(isRu),
        subtitle = "PharosSuite",
        sections = sections,
        onBack = onBack,
        modifier = modifier
    )
}

internal fun buildRussianSuiteGuideSections(): List<PharosGuideSection> = listOf(
    editionsSectionRu(),
    offlineUpdatesSectionRu(),
    verificationSectionRu(),
    installPermissionSectionRu(),
    standaloneInstallSectionRu(),
    technicalDetailsSectionRu()
)

internal fun buildEnglishSuiteGuideSections(): List<PharosGuideSection> = listOf(
    editionsSectionEn(),
    offlineUpdatesSectionEn(),
    verificationSectionEn(),
    installPermissionSectionEn(),
    standaloneInstallSectionEn(),
    technicalDetailsSectionEn()
)

private fun editionsSectionRu() = PharosGuideSection(
    id = "editions",
    title = "Чем отличаются Offline и Standard",
    summary = "Доступ в сеть, синхронизация по выбору и сохранность данных при переходе",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "editions_comparison",
            title = "Две редакции одного приложения",
            body = "Обе редакции имеют одинаковый интерфейс, зашифрованные резервные копии и локальное хранилище. " +
                "Главное отличие — есть ли у самого приложения доступ к интернету.",
            keywords = listOf("offline", "standard", "офлайн", "стандарт", "редакция", "интернет", "сеть", "облако", "синхронизация"),
            table = PharosGuideTable(
                headers = listOf("Свойство", "Offline", "Standard"),
                rows = listOf(
                    listOf("Доступ в сеть", "Отсутствует", "По выбору"),
                    listOf("Синхронизация", "Выкл.", "По выбору"),
                    listOf("Резервные копии", "Да", "Да"),
                    listOf("Обновления", "Через PharosSuite", "Через PharosSuite")
                ),
                caption = "Редакцию по умолчанию для новых установок можно выбрать в разделе «Настройки»."
            ),
            callout = PharosGuideCallout(
                title = "Смена редакции без потери данных",
                body = "Обе редакции подписаны одним официальным ключом Pharos, поэтому переход между Offline и Standard сохраняет локальные данные.",
                tone = PharosCalloutTone.INFO
            )
        )
    )
)

private fun editionsSectionEn() = PharosGuideSection(
    id = "editions",
    title = "Offline vs Standard editions",
    summary = "Network access, optional sync, and keeping local data when switching",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "editions_comparison",
            title = "Two builds of the same app",
            body = "Both editions share the same interface, encrypted backups, and local storage. " +
                "The key difference is whether the app itself can access the internet at all.",
            keywords = listOf("offline", "standard", "edition", "internet", "network", "cloud", "sync"),
            table = PharosGuideTable(
                headers = listOf("Feature", "Offline", "Standard"),
                rows = listOf(
                    listOf("Internet access", "Removed", "Optional"),
                    listOf("Cloud sync", "Off", "Opt-in"),
                    listOf("Encrypted backups", "Yes", "Yes"),
                    listOf("Updates", "Via PharosSuite", "Via PharosSuite")
                ),
                caption = "Set your preferred edition for fresh installs in PharosSuite Settings."
            ),
            callout = PharosGuideCallout(
                title = "Switching keeps local data",
                body = "Both editions use the same official Pharos signing key, so updating from Offline to Standard (or back) preserves local data.",
                tone = PharosCalloutTone.INFO
            )
        )
    )
)

private fun offlineUpdatesSectionRu() = PharosGuideSection(
    id = "offline_updates",
    title = "Как обновляются офлайн-версии через PharosSuite",
    summary = "Только PharosSuite проверяет обновления, а сами приложения остаются офлайн",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "offline_update_flow",
            title = "Обновления без выхода офлайн-приложений в сеть",
            body = "Сами офлайн-приложения не умеют подключаться к интернету. " +
                "PharosSuite запрашивает список свежих версий, скачивает нужный файл, проверяет целостность и подпись файла на устройстве, " +
                "после чего передаёт проверенный пакет системному установщику Android.",
            keywords = listOf("обновление", "офлайн", "offline", "установщик", "фоновая проверка", "целостность"),
            callout = PharosGuideCallout(
                title = "Нулевой доступ в сеть сохраняется",
                body = "После обновления офлайн-сборка по-прежнему не получает доступ в интернет. PharosSuite дополнительно проверяет это перед установкой.",
                tone = PharosCalloutTone.NEUTRAL
            )
        )
    )
)

private fun offlineUpdatesSectionEn() = PharosGuideSection(
    id = "offline_updates",
    title = "How offline editions update through PharosSuite",
    summary = "Only PharosSuite checks for updates while offline apps stay completely offline",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "offline_update_flow",
            title = "Updating without giving offline apps network access",
            body = "Offline apps cannot open network connections on their own. " +
                "PharosSuite checks for new versions, downloads the package, checks file integrity and signature on your device, " +
                "and hands the verified update to the Android installer.",
            keywords = listOf("update", "offline", "installer", "background check", "integrity"),
            callout = PharosGuideCallout(
                title = "Zero network access stays intact",
                body = "Updated offline builds still have zero internet access. PharosSuite checks this before handing any update to Android.",
                tone = PharosCalloutTone.NEUTRAL
            )
        )
    )
)

private fun verificationSectionRu() = PharosGuideSection(
    id = "verification",
    title = "Проверка целостности и подписи файлов",
    summary = "Что проверяется локально до передачи установки системе Android",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "integrity_checks",
            title = "Двойная проверка подлинности",
            body = "Каждый загруженный файл проходит две обязательные проверки прямо на телефоне: проверку целостности файла по опубликованному проверочному файлу " +
                "и сравнение подписи с официальным ключом разработчика (отдельный ключ для Pharos и отдельный ключ для Arca). " +
                "Загрузка разрешена только с официальных адресов проекта. Точные отпечатки ключей приведены в разделе «Технические подробности» ниже.",
            keywords = listOf("целостность", "подпись", "ключ", "безопасность", "подлинность", "arca"),
            callout = PharosGuideCallout(
                title = "Если подпись не совпадает",
                body = "Файл немедленно удаляется и не передаётся Android. Ошибка обычно означает, что ранее была установлена тестовая сборка с другим ключом.",
                tone = PharosCalloutTone.CAUTION
            )
        )
    )
)

private fun verificationSectionEn() = PharosGuideSection(
    id = "verification",
    title = "File integrity and signature verification",
    summary = "Local checks run before Android receives any downloaded app",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "integrity_checks",
            title = "Two mandatory authenticity checks",
            body = "Every downloaded package goes through two local checks on your device: verifying file integrity against the published verification record " +
                "and confirming that the developer signature matches the official key for that app (Pharos or Arca). " +
                "Downloads are restricted to official project sources. Full key fingerprints live in Technical details below.",
            keywords = listOf("integrity", "signature", "key", "security", "authenticity", "verify", "arca"),
            callout = PharosGuideCallout(
                title = "If a signature mismatch occurs",
                body = "The file is deleted immediately and never sent to Android. This usually happens only when an earlier test or third-party build is installed.",
                tone = PharosCalloutTone.CAUTION
            )
        )
    )
)

private fun installPermissionSectionRu() = PharosGuideSection(
    id = "install_permission",
    title = "Зачем нужно разрешение на установку",
    summary = "Системное требование Android для приложений вне магазинов",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "unknown_apps_permission",
            title = "Вы всегда подтверждаете установку вручную",
            body = "Android 8 и новее требуют отдельное разрешение «Установка неизвестных приложений» для любого источника вне магазина. " +
                "Оно позволяет PharosSuite лишь открыть системное окно установки — без вашего подтверждения пакет не установится.",
            keywords = listOf("разрешение", "установка", "неизвестные источники", "android"),
            callout = PharosGuideCallout(
                title = "Можно отозвать в любой момент",
                body = "Разрешение выдаётся только для PharosSuite и легко отключается в настройках Android или прямо через раздел настроек приложения.",
                tone = PharosCalloutTone.INFO
            )
        )
    )
)

private fun installPermissionSectionEn() = PharosGuideSection(
    id = "install_permission",
    title = "Why Android asks for install permission",
    summary = "Standard Android policy for apps installed outside a store",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "unknown_apps_permission",
            title = "You always confirm each install",
            body = "Android 8 and later require the per-app \"Install unknown apps\" permission for any non-store updater. " +
                "Granting it only lets PharosSuite open Android's system install prompt — nothing installs silently without your tap.",
            keywords = listOf("permission", "install", "unknown apps", "android"),
            callout = PharosGuideCallout(
                title = "Revocable anytime",
                body = "The permission applies only to PharosSuite and can be turned off anytime in Android system settings.",
                tone = PharosCalloutTone.INFO
            )
        )
    )
)

private fun standaloneInstallSectionRu() = PharosGuideSection(
    id = "standalone_install",
    title = "Отдельная установка без PharosSuite",
    summary = "PharosSuite не обязателен — приложения всегда можно скачать и проверить вручную",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "manual_install_overview",
            title = "PharosSuite полностью опционален",
            body = "Любое приложение семейства можно скачать напрямую со страницы проекта, не устанавливая PharosSuite. " +
                "Сохраните установочный файл и файл проверки целостности рядом, сверьте целостность и подпись файла и установите его вручную. " +
                "Ссылки и команды для терминала собраны в разделе «Технические подробности» ниже.",
            keywords = listOf("вручную", "без pharossuite", "отдельная установка", "проверка")
        )
    )
)

private fun standaloneInstallSectionEn() = PharosGuideSection(
    id = "standalone_install",
    title = "Standalone installation without PharosSuite",
    summary = "PharosSuite is optional — you can always download and verify apps manually",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "manual_install_overview",
            title = "PharosSuite is completely optional",
            body = "Every app in the family can be downloaded directly from the project page without installing PharosSuite. " +
                "Save the package and its integrity file together, verify file integrity and signature yourself, and install manually. " +
                "Direct URLs and terminal commands are listed in Technical details below.",
            keywords = listOf("manual", "standalone", "without pharossuite", "verify")
        )
    )
)

private fun technicalDetailsSectionRu() = PharosGuideSection(
    id = SUITE_HELP_TECHNICAL_DETAILS_SECTION_ID,
    title = "Технические подробности",
    summary = "SHA-256, APK Signing Scheme, GitHub Releases, PackageInstaller, флаги и отпечатки ключей",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "tech_crypto_and_hosts",
            title = "Проверка SHA-256, APK Signing Scheme и узлы GitHub Releases",
            body = "Каждый APK скачивается только по HTTPS с разрешённых узлов GitHub Releases (github.com/team-ph4r0s, objects.githubusercontent.com, release-assets.githubusercontent.com, api.github.com). " +
                "Контрольная сумма SHA-256 сравнивается в постоянном времени с опубликованным SHA256SUMS.txt или <файл>.sha256, а подпись архива по APK Signing Scheme проверяется на наличие единственного сертификата, совпадающего с закреплённым ключом.",
            keywords = listOf(
                "SHA-256", "SHA256SUMS.txt", "APK Signing Scheme", "GitHub Releases",
                "HTTPS", "сертификат", "отпечаток", "org.arca.viewer"
            ),
            codeExamples = listOf(
                PharosGuideCodeExample(
                    label = "SHA-256 сертификата приложений Pharos",
                    code = OFFICIAL_CERT_SHA256_FORMATTED,
                    caption = "Тот же отпечаток отображается в «Настройки» → «Проверка и сеть»."
                ),
                PharosGuideCodeExample(
                    label = "SHA-256 сертификата Arca (org.arca.viewer, 0 разрешений)",
                    code = ARCA_OFFICIAL_CERT_SHA256_FORMATTED,
                    caption = "Закреплён отдельно для пакета org.arca.viewer."
                )
            )
        ),
        PharosGuideItem(
            id = "tech_installer_and_security",
            title = "PackageInstaller, разрешения и защитные флаги Android",
            body = "Перед передачей в android.content.pm.PackageInstaller поток APK повторно хешируется по SHA-256 для защиты от подмены файла на диске. " +
                "Установщик запрашивает системное разрешение REQUEST_INSTALL_PACKAGES, а офлайн-сборки проверяются на отсутствие android.permission.INTERNET в манифесте. " +
                "Уведомления об обновлениях используют POST_NOTIFICATIONS (Android 13+) и PendingIntent.FLAG_IMMUTABLE для открытия приложения. " +
                "Защита экрана применяет WindowManager.LayoutParams.FLAG_SECURE; резервное копирование Android отключено (android:allowBackup=\"false\"), незашифрованный HTTP запрещён (android:usesCleartextTraffic=\"false\").",
            keywords = listOf(
                "PackageInstaller", "REQUEST_INSTALL_PACKAGES", "POST_NOTIFICATIONS",
                "FLAG_IMMUTABLE", "FLAG_SECURE", "INTERNET", "allowBackup", "usesCleartextTraffic"
            )
        ),
        PharosGuideItem(
            id = "tech_manual_cli",
            title = "Ручная проверка релизов GitHub Releases в терминале",
            body = "Для независимой проверки скачайте APK и файл контрольных сумм со страницы GitHub Releases организации, проверьте SHA-256 утилитой sha256sum и сверьте сертификат командой apksigner.",
            keywords = listOf("GitHub Releases", "sha256sum", "apksigner", "SHA256SUMS.txt"),
            codeExamples = listOf(
                PharosGuideCodeExample(
                    label = "Страница организации на GitHub",
                    code = SupportLinks.ORG_URL,
                    caption = "Выберите репозиторий нужного приложения и перейдите в раздел Releases."
                ),
                PharosGuideCodeExample(
                    label = "Проверка SHA-256 в терминале",
                    code = "sha256sum -c SHA256SUMS.txt --ignore-missing",
                    caption = "Команда должна вывести OK для загруженного APK-файла."
                ),
                PharosGuideCodeExample(
                    label = "Проверка подписи APK",
                    code = "apksigner verify --print-certs app-notes-offline-release.apk",
                    caption = "Сравните выведенный SHA-256 сертификата с закреплённым отпечатком выше."
                )
            )
        )
    )
)

private fun technicalDetailsSectionEn() = PharosGuideSection(
    id = SUITE_HELP_TECHNICAL_DETAILS_SECTION_ID,
    title = "Technical details",
    summary = "SHA-256 digests, APK Signing Scheme, GitHub Releases, PackageInstaller, flags, and pinned fingerprints",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "tech_crypto_and_hosts",
            title = "SHA-256 verification, APK Signing Scheme, and GitHub Releases hosts",
            body = "Every APK is downloaded strictly over HTTPS from allowlisted GitHub Releases endpoints (github.com/team-ph4r0s, objects.githubusercontent.com, release-assets.githubusercontent.com, api.github.com). " +
                "The file's SHA-256 digest is compared in constant time against the published SHA256SUMS.txt or <file>.sha256 record, and the APK Signing Scheme signature is checked to contain a single certificate matching the pinned release key.",
            keywords = listOf(
                "SHA-256", "SHA256SUMS.txt", "APK Signing Scheme", "GitHub Releases",
                "HTTPS", "certificate", "fingerprint", "org.arca.viewer"
            ),
            codeExamples = listOf(
                PharosGuideCodeExample(
                    label = "Pharos apps signing certificate SHA-256",
                    code = OFFICIAL_CERT_SHA256_FORMATTED,
                    caption = "The same fingerprint is always available under Settings → Verification and network."
                ),
                PharosGuideCodeExample(
                    label = "Arca signing certificate SHA-256 (org.arca.viewer, 0 permissions)",
                    code = ARCA_OFFICIAL_CERT_SHA256_FORMATTED,
                    caption = "Pinned separately for org.arca.viewer."
                )
            )
        ),
        PharosGuideItem(
            id = "tech_installer_and_security",
            title = "PackageInstaller, permissions, and Android security flags",
            body = "While streaming a verified APK into android.content.pm.PackageInstaller, PharosSuite re-hashes the stream with SHA-256 before session commit to prevent on-disk tampering. " +
                "Installation handoff uses per-app REQUEST_INSTALL_PACKAGES, and offline APK manifests are verified to declare zero android.permission.INTERNET entries. " +
                "Update notifications use POST_NOTIFICATIONS (Android 13+) and PendingIntent.FLAG_IMMUTABLE for app-launch intents. " +
                "Screen protection applies WindowManager.LayoutParams.FLAG_SECURE; Android cloud backup is disabled (android:allowBackup=\"false\") and cleartext HTTP is blocked (android:usesCleartextTraffic=\"false\").",
            keywords = listOf(
                "PackageInstaller", "REQUEST_INSTALL_PACKAGES", "POST_NOTIFICATIONS",
                "FLAG_IMMUTABLE", "FLAG_SECURE", "INTERNET", "allowBackup", "usesCleartextTraffic"
            )
        ),
        PharosGuideItem(
            id = "tech_manual_cli",
            title = "Manual verification from GitHub Releases",
            body = "To verify independently without PharosSuite, download the APK and checksum file from GitHub Releases, check the SHA-256 digest with sha256sum, and inspect the signing certificate with apksigner.",
            keywords = listOf("GitHub Releases", "sha256sum", "apksigner", "SHA256SUMS.txt"),
            codeExamples = listOf(
                PharosGuideCodeExample(
                    label = "Organization GitHub page",
                    code = SupportLinks.ORG_URL,
                    caption = "Open the repository for the app you want and navigate to Releases."
                ),
                PharosGuideCodeExample(
                    label = "Verify SHA-256 locally",
                    code = "sha256sum -c SHA256SUMS.txt --ignore-missing",
                    caption = "Confirm the command prints OK for the APK you downloaded."
                ),
                PharosGuideCodeExample(
                    label = "Inspect APK signing certificate",
                    code = "apksigner verify --print-certs app-notes-offline-release.apk",
                    caption = "Match the printed certificate SHA-256 digest against the pinned fingerprint above."
                )
            )
        )
    )
)
