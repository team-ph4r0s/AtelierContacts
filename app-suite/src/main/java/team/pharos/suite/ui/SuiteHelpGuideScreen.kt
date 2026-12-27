package team.pharos.suite.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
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

@Composable
fun SuiteHelpGuideScreen(
    isRu: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sections = remember(isRu) {
        if (isRu) buildRussianSuiteGuideSections() else buildEnglishSuiteGuideSections()
    }

    PharosHelpGuideScreen(
        title = if (isRu) "Справка и руководство" else "Help & guide",
        subtitle = "PharosSuite",
        sections = sections,
        onBack = onBack,
        modifier = modifier
    )
}

private fun buildRussianSuiteGuideSections(): List<PharosGuideSection> = listOf(
    editionsSectionRu(),
    offlineUpdatesSectionRu(),
    verificationSectionRu(),
    installPermissionSectionRu(),
    standaloneGithubSectionRu()
)

private fun buildEnglishSuiteGuideSections(): List<PharosGuideSection> = listOf(
    editionsSectionEn(),
    offlineUpdatesSectionEn(),
    verificationSectionEn(),
    installPermissionSectionEn(),
    standaloneGithubSectionEn()
)

private fun editionsSectionRu() = PharosGuideSection(
    id = "editions",
    title = "Чем отличаются Offline и Standard",
    summary = "Право на интернет, синхронизация и сохранность данных при смене редакции",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "editions_comparison",
            title = "Две редакции одного приложения",
            body = "Обе редакции имеют одинаковый интерфейс, шифрование резервных копий и локальную базу данных. " +
                "Главное отличие — наличие разрешения INTERNET в манифесте Android.",
            keywords = listOf("offline", "standard", "офлайн", "стандарт", "редакция", "интернет", "сеть", "облако"),
            table = PharosGuideTable(
                headers = listOf("Свойство", "Offline", "Standard"),
                rows = listOf(
                    listOf("Интернет", "Нет", "По запросу"),
                    listOf("E2EE-синк", "Выкл.", "По выбору"),
                    listOf("Копии", "Да", "Да"),
                    listOf("Обновления", "Через PharosSuite", "Через PharosSuite")
                ),
                caption = "Выбор по умолчанию для новых установок задаётся в «Настройках» PharosSuite."
            ),
            callout = PharosGuideCallout(
                title = "Смена редакции без потери данных",
                body = "Обе сборки подписаны одним ключом Pharos, поэтому переход между Offline и Standard сохраняет локальные данные.",
                tone = PharosCalloutTone.INFO
            )
        )
    )
)

private fun editionsSectionEn() = PharosGuideSection(
    id = "editions",
    title = "Offline vs Standard editions",
    summary = "Internet permission, optional sync, and keeping local data when switching",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "editions_comparison",
            title = "Two builds of the same app",
            body = "Both editions share the same interface, encrypted backups, and local database. " +
                "The only difference is whether the Android manifest declares the INTERNET permission.",
            keywords = listOf("offline", "standard", "edition", "internet", "network", "cloud", "sync"),
            table = PharosGuideTable(
                headers = listOf("Feature", "Offline", "Standard"),
                rows = listOf(
                    listOf("Internet access", "Removed", "Optional"),
                    listOf("Cloud sync", "Off", "Opt-in"),
                    listOf(".phvault backups", "Yes", "Yes"),
                    listOf("Updates", "Via PharosSuite", "Via PharosSuite")
                ),
                caption = "Set your preferred edition for fresh installs in PharosSuite Settings."
            ),
            callout = PharosGuideCallout(
                title = "Switching keeps local data",
                body = "Both editions use the same Pharos signing key, so updating from Offline to Standard (or back) preserves local data.",
                tone = PharosCalloutTone.INFO
            )
        )
    )
)

private fun offlineUpdatesSectionRu() = PharosGuideSection(
    id = "offline_updates",
    title = "Как обновляются офлайн-версии через PharosSuite",
    summary = "Единственное приложение с доступом к списку релизов GitHub",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "offline_update_flow",
            title = "Обновления без выхода офлайн-приложений в сеть",
            body = "Сами офлайн-приложения не умеют подключаться к интернету. " +
                "PharosSuite запрашивает список релизов GitHub, скачивает нужный APK и файл SHA256SUMS.txt, проверяет целостность и подпись, " +
                "после чего передаёт файл системному установщику Android.",
            keywords = listOf("обновление", "офлайн", "offline", "github", "установщик", "фоновая проверка"),
            callout = PharosGuideCallout(
                title = "Нулевой доступ в сеть сохраняется",
                body = "После обновления офлайн-сборка по-прежнему не получает разрешение INTERNET. PharosSuite дополнительно проверяет это перед установкой.",
                tone = PharosCalloutTone.NEUTRAL
            )
        )
    )
)

private fun offlineUpdatesSectionEn() = PharosGuideSection(
    id = "offline_updates",
    title = "How offline editions update through PharosSuite",
    summary = "Only the hub contacts GitHub release endpoints",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "offline_update_flow",
            title = "Updating without giving offline apps network access",
            body = "Offline apps cannot open network connections on their own. " +
                "PharosSuite checks public GitHub releases, downloads the APK and SHA256SUMS.txt, verifies integrity and signature, " +
                "and hands the verified package to the Android installer.",
            keywords = listOf("update", "offline", "github", "installer", "background check"),
            callout = PharosGuideCallout(
                title = "Zero network access stays intact",
                body = "Updated offline builds still have no INTERNET permission. PharosSuite explicitly checks the APK manifest before handing it off.",
                tone = PharosCalloutTone.NEUTRAL
            )
        )
    )
)

private fun verificationSectionRu() = PharosGuideSection(
    id = "verification",
    title = "Проверка SHA-256 и сертификата подписи",
    summary = "Что проверяется локально перед передачей APK системе Android",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "integrity_checks",
            title = "Двойная проверка подлинности",
            body = "Каждый загруженный файл проходит две обязательные проверки: сверку контрольной суммы SHA-256 с опубликованным SHA256SUMS.txt или <файл>.sha256 " +
                "и сравнение сертификата подписи APK с закреплённым ключом соответствующего приложения (Pharos или Arca). Запросы разрешены только по HTTPS с узлов GitHub.",
            keywords = listOf("sha-256", "sha256", "подпись", "сертификат", "отпечаток", "ключ", "безопасность", "https", "arca"),
            codeExamples = listOf(
                PharosGuideCodeExample(
                    label = "SHA-256 сертификата приложений Pharos",
                    code = OFFICIAL_CERT_SHA256_FORMATTED,
                    caption = "Тот же отпечаток указан в разделе «Настройки» → «Безопасность и приватность»."
                ),
                PharosGuideCodeExample(
                    label = "SHA-256 сертификата Arca (только офлайн, 0 разрешений)",
                    code = ARCA_OFFICIAL_CERT_SHA256_FORMATTED,
                    caption = "Закреплён отдельно для пакета org.arca.viewer."
                )
            ),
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
    title = "SHA-256 and signing certificate verification",
    summary = "Checks run locally before Android receives any APK",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "integrity_checks",
            title = "Two mandatory verification steps",
            body = "Every downloaded APK is checked against the published SHA256SUMS.txt or <file>.sha256 digest and verified to contain a single signing certificate " +
                "matching the pinned release key for that app (Pharos or Arca). Connections are restricted to HTTPS on allowed GitHub hosts.",
            keywords = listOf("sha-256", "sha256", "signature", "certificate", "fingerprint", "pinned key", "security", "https", "arca"),
            codeExamples = listOf(
                PharosGuideCodeExample(
                    label = "Pharos apps signing certificate SHA-256",
                    code = OFFICIAL_CERT_SHA256_FORMATTED,
                    caption = "The same fingerprint is always available under Settings → Security & privacy."
                ),
                PharosGuideCodeExample(
                    label = "Arca signing certificate SHA-256 (offline only, 0 permissions)",
                    code = ARCA_OFFICIAL_CERT_SHA256_FORMATTED,
                    caption = "Pinned separately for org.arca.viewer."
                )
            ),
            callout = PharosGuideCallout(
                title = "If a signature mismatch occurs",
                body = "The file is deleted immediately and never sent to Android. This usually happens only when an earlier debug or third-party build is installed.",
                tone = PharosCalloutTone.CAUTION
            )
        )
    )
)

private fun installPermissionSectionRu() = PharosGuideSection(
    id = "install_permission",
    title = "Зачем нужно разрешение на установку APK",
    summary = "Системное требование Android для приложений вне магазинов",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "unknown_apps_permission",
            title = "Вы всегда подтверждаете установку вручную",
            body = "Android 8 и новее требуют отдельное разрешение «Установка неизвестных приложений» для любого источника вне магазина. " +
                "Оно позволяет PharosSuite лишь открыть системное окно установки — без вашего подтверждения пакет не установится.",
            keywords = listOf("разрешение", "установка", "apk", "неизвестные источники", "android"),
            callout = PharosGuideCallout(
                title = "Можно отозвать в любой момент",
                body = "Разрешение выдаётся только для PharosSuite и легко отключается в настройках Android или прямо через строку статуса в приложении.",
                tone = PharosCalloutTone.INFO
            )
        )
    )
)

private fun installPermissionSectionEn() = PharosGuideSection(
    id = "install_permission",
    title = "Why Android asks for APK install permission",
    summary = "Standard Android policy for apps installed outside a store",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "unknown_apps_permission",
            title = "You always confirm each install",
            body = "Android 8 and later require the per-app \"Install unknown apps\" permission for any non-store updater. " +
                "Granting it only lets PharosSuite open Android's system install prompt — nothing installs silently without your tap.",
            keywords = listOf("permission", "install", "apk", "unknown apps", "android"),
            callout = PharosGuideCallout(
                title = "Revocable anytime",
                body = "The permission applies only to PharosSuite and can be turned off anytime in Android system settings.",
                tone = PharosCalloutTone.INFO
            )
        )
    )
)

private fun standaloneGithubSectionRu() = PharosGuideSection(
    id = "standalone_github",
    title = "Отдельная установка с GitHub (без PharosSuite)",
    summary = "Скачивание и независимая проверка контрольных сумм вручную",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "manual_github_install",
            title = "PharosSuite не обязателен",
            body = "Любое приложение можно скачать напрямую из релизов на GitHub, не устанавливая PharosSuite. " +
                "Сохраните APK и файл SHA256SUMS.txt в одну папку, сверьте контрольную сумму и подпись, затем установите файл вручную.",
            keywords = listOf("github", "вручную", "без pharossuite", "sha256sum", "apksigner", "отдельная установка"),
            codeExamples = listOf(
                PharosGuideCodeExample(
                    label = "Страница релизов организации",
                    code = SupportLinks.ORG_URL,
                    caption = "Выберите репозиторий нужного приложения и перейдите в раздел Releases."
                ),
                PharosGuideCodeExample(
                    label = "Проверка суммы в терминале",
                    code = "sha256sum -c SHA256SUMS.txt --ignore-missing",
                    caption = "Результат должен показать OK для выбранного APK-файла."
                )
            )
        )
    )
)

private fun standaloneGithubSectionEn() = PharosGuideSection(
    id = "standalone_github",
    title = "Standalone installation from GitHub (without PharosSuite)",
    summary = "Download releases directly and verify checksums yourself",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "manual_github_install",
            title = "PharosSuite is completely optional",
            body = "Every app can be downloaded directly from GitHub Releases without installing PharosSuite. " +
                "Save the APK and SHA256SUMS.txt in the same folder, verify the checksum and signer, and install manually.",
            keywords = listOf("github", "manual", "standalone", "without pharossuite", "sha256sum", "apksigner"),
            codeExamples = listOf(
                PharosGuideCodeExample(
                    label = "Organization releases",
                    code = SupportLinks.ORG_URL,
                    caption = "Open the repository for the app you want and navigate to Releases."
                ),
                PharosGuideCodeExample(
                    label = "Verify checksum locally",
                    code = "sha256sum -c SHA256SUMS.txt --ignore-missing",
                    caption = "Confirm the command prints OK for the APK you downloaded."
                )
            )
        )
    )
)
