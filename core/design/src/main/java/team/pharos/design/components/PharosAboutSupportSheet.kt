package team.pharos.design.components

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import java.util.Locale
import team.pharos.common.SupportLinks
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing

private const val LICENSE_LABEL = "GPL-3.0-or-later (§7(b))"

private val PharosOrgHandlesFallback = listOf(
    "@team-ph4r0s",
    "@ph4r0s-team"
)

private val PharosDeveloperHandlesFallback = listOf(
    "@Johnny-Wickky",
    "@bezpaniki-arch",
    "@ghostoftheeleven"
)

@Immutable
data class PharosAboutStrings(
    val detailsSectionTitle: String,
    val editionLabel: String,
    val licenseLabel: String,
    val repositoryTitle: String,
    val repositoryCopyLabel: String,
    val privacyTitle: String,
    val authorsSectionTitle: String,
    val organizationTitle: String,
    val contributorsTitle: String,
    val supportSectionTitle: String,
    val supportDescription: String,
    val supportOpenLabel: String,
    val supportCopyLabel: String,
    val supportUrlCopyLabel: String,
    val openLinkContentDescription: String,
    val copyContentDescription: String
) {
    companion object {
        fun defaultFor(locale: Locale = Locale.getDefault()): PharosAboutStrings {
            return if (locale.language.equals("ru", ignoreCase = true)) {
                russian()
            } else {
                english()
            }
        }

        fun russian(): PharosAboutStrings = PharosAboutStrings(
            detailsSectionTitle = "О приложении",
            editionLabel = "Сборка",
            licenseLabel = "Лицензия",
            repositoryTitle = "Исходный код",
            repositoryCopyLabel = "Ссылка на репозиторий",
            privacyTitle = "Политика конфиденциальности",
            authorsSectionTitle = "Авторы",
            organizationTitle = "Pharos Team",
            contributorsTitle = "Разработчики",
            supportSectionTitle = "Поддержка проекта",
            supportDescription = "Приложение распространяется бесплатно и без рекламы. " +
                "Если оно полезно, вы можете добровольно поддержать разработку на lava.top.",
            supportOpenLabel = "Открыть страницу поддержки",
            supportCopyLabel = "Скопировать ссылку",
            supportUrlCopyLabel = "Ссылка для поддержки",
            openLinkContentDescription = "Открыть ссылку",
            copyContentDescription = "Скопировать"
        )

        fun english(): PharosAboutStrings = PharosAboutStrings(
            detailsSectionTitle = "About",
            editionLabel = "Edition",
            licenseLabel = "License",
            repositoryTitle = "Source repository",
            repositoryCopyLabel = "Repository URL",
            privacyTitle = "Privacy policy",
            authorsSectionTitle = "Authors",
            organizationTitle = "Pharos Team",
            contributorsTitle = "Developers",
            supportSectionTitle = "Support development",
            supportDescription = "This app is free, open source, and ad-free. " +
                "If you find it useful, you can voluntarily support development on lava.top.",
            supportOpenLabel = "Open support page",
            supportCopyLabel = "Copy link",
            supportUrlCopyLabel = "Support URL",
            openLinkContentDescription = "Open link",
            copyContentDescription = "Copy"
        )
    }
}

@Composable
fun PharosAboutSupportContent(
    appName: String,
    versionName: String,
    editionLabel: String,
    onOpenUrl: (String) -> Unit,
    onCopyText: (String, String) -> Unit,
    modifier: Modifier = Modifier,
    strings: PharosAboutStrings = defaultPharosAboutStrings()
) {
    val orgHandles = remember {
        (SupportLinks.ORG_HANDLES + PharosOrgHandlesFallback).distinct()
    }
    val developerHandles = remember {
        (SupportLinks.DEVELOPER_HANDLES + PharosDeveloperHandlesFallback).distinct()
    }
    val actionShape = RoundedCornerShape(PharosCornerRadius.control)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = appName,
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "$versionName · $editionLabel",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        PharosGroupedSection(title = strings.detailsSectionTitle) {
            PharosListRow(
                title = strings.editionLabel,
                meta = editionLabel
            )
            PharosInsetDivider(startIndent = 16.dp)
            PharosListRow(
                title = strings.licenseLabel,
                meta = LICENSE_LABEL
            )
            PharosInsetDivider(startIndent = 16.dp)
            PharosListRow(
                title = strings.repositoryTitle,
                subtitle = SupportLinks.REPO_URL,
                onClick = { onOpenUrl(SupportLinks.REPO_URL) },
                trailing = {
                    IconButton(
                        onClick = { onCopyText(strings.repositoryCopyLabel, SupportLinks.REPO_URL) },
                        modifier = Modifier.size(PharosSpacing.minTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = strings.copyContentDescription,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            )
            PharosInsetDivider(startIndent = 16.dp)
            PharosListRow(
                title = strings.privacyTitle,
                subtitle = SupportLinks.PRIVACY_URL,
                onClick = { onOpenUrl(SupportLinks.PRIVACY_URL) },
                trailing = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .size(18.dp)
                    )
                }
            )
        }

        PharosGroupedSection(title = strings.authorsSectionTitle) {
            PharosListRow(
                title = "${strings.organizationTitle} (${orgHandles.joinToString(separator = ", ")})",
                subtitle = SupportLinks.ORG_URL,
                singleLineTitle = false,
                onClick = { onOpenUrl(SupportLinks.ORG_URL) },
                trailing = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .size(18.dp)
                    )
                }
            )
            PharosInsetDivider(startIndent = 16.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = strings.contributorsTitle,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = developerHandles.joinToString(separator = ", "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        PharosGroupedSection(title = strings.supportSectionTitle) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = strings.supportDescription,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = SupportLinks.DONATION_URL,
                    style = MaterialTheme.typography.bodySmall,
                    color = PharosTheme.colors.accentInk
                )
                Spacer(modifier = Modifier.height(2.dp))
                Button(
                    onClick = { onOpenUrl(SupportLinks.DONATION_URL) },
                    shape = actionShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = strings.supportOpenLabel,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
                OutlinedButton(
                    onClick = { onCopyText(strings.supportUrlCopyLabel, SupportLinks.DONATION_URL) },
                    shape = actionShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = strings.supportCopyLabel,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

fun openExternalUrl(context: Context, url: String): Boolean {
    val trimmed = url.trim()
    if (trimmed.isEmpty()) return false
    val uri = trimmed.toUri()
    val scheme = uri.scheme?.lowercase(Locale.ROOT)
    if (scheme != "https" && scheme != "http") return false

    val intent = Intent(Intent.ACTION_VIEW, uri).apply {
        addCategory(Intent.CATEGORY_BROWSABLE)
        if (context !is Activity) {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    return try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        copyToClipboard(context, label = "URL", text = trimmed)
        false
    }
}

@Composable
private fun defaultPharosAboutStrings(): PharosAboutStrings {
    val configuration = LocalConfiguration.current
    val locale = configuration.locales.takeIf { !it.isEmpty }?.get(0) ?: Locale.getDefault()
    return remember(locale) { PharosAboutStrings.defaultFor(locale) }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}
