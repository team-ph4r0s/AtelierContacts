package team.pharos.files.remote.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GppBad
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.files.remote.HostKeyVerificationResult
import team.pharos.files.remote.RemoteProtocol

private val HairlineWidth = 0.5.dp
private val BannerBorderWidth = 1.dp
private val IconSize = 24.dp
private val SmallIconSize = 18.dp
private const val TINT_ALPHA = 0.12f
private const val BORDER_ALPHA = 0.45f

@Composable
internal fun isRussianLocale(): Boolean {
    val configuration = LocalConfiguration.current
    val locale = ConfigurationCompat.getLocales(configuration).get(0)
    return locale?.language?.equals("ru", ignoreCase = true) == true
}

internal fun protocolDisplayName(protocol: RemoteProtocol, isRu: Boolean): String = when (protocol) {
    RemoteProtocol.SFTP -> "SFTP"
    RemoteProtocol.FTPS_EXPLICIT -> if (isRu) "FTPS (явный TLS)" else "FTPS (explicit)"
    RemoteProtocol.FTPS_IMPLICIT -> if (isRu) "FTPS (неявный TLS)" else "FTPS (implicit)"
    RemoteProtocol.FTP -> if (isRu) "FTP (без шифр.)" else "FTP (plaintext)"
    RemoteProtocol.WEBDAV -> "WebDAV"
    RemoteProtocol.SMB -> "SMB"
}

internal fun protocolShortBadge(protocol: RemoteProtocol): String = when (protocol) {
    RemoteProtocol.SFTP -> "SFTP"
    RemoteProtocol.FTPS_EXPLICIT -> "FTPS"
    RemoteProtocol.FTPS_IMPLICIT -> "FTPS"
    RemoteProtocol.FTP -> "FTP"
    RemoteProtocol.WEBDAV -> "WebDAV"
    RemoteProtocol.SMB -> "SMB"
}

@Composable
internal fun PlaintextFtpWarningBanner(
    isRu: Boolean,
    modifier: Modifier = Modifier
) {
    val danger = PharosTheme.colors.danger
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PharosCornerRadius.control),
        color = danger.copy(alpha = TINT_ALPHA),
        border = BorderStroke(BannerBorderWidth, danger.copy(alpha = BORDER_ALPHA))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PharosSpacing.sm),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Rounded.Warning,
                contentDescription = null,
                tint = danger,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(SmallIconSize)
            )
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = if (isRu) {
                        "Незашифрованное соединение FTP"
                    } else {
                        "Unencrypted FTP connection"
                    },
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = danger
                )
                Text(
                    text = if (isRu) {
                        "Логин, пароль и содержимое файлов передаются открытым текстом. Используйте SFTP или FTPS, если сервер их поддерживает."
                    } else {
                        "Your username, password, and file contents travel in plaintext. Prefer SFTP or FTPS when available."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
fun TofuPromptDialog(
    verification: HostKeyVerificationResult,
    onTrustUnknown: (HostKeyVerificationResult.Unknown) -> Unit,
    onReplaceMismatch: (HostKeyVerificationResult.Mismatch) -> Unit,
    onCancel: () -> Unit
) {
    val isRu = isRussianLocale()
    val haptics = rememberPharosHaptics()

    when (verification) {
        is HostKeyVerificationResult.Unknown -> {
            UnknownHostKeyDialog(
                verification = verification,
                isRu = isRu,
                onTrust = {
                    haptics.confirm()
                    onTrustUnknown(verification)
                },
                onCancel = {
                    haptics.tick()
                    onCancel()
                }
            )
        }

        is HostKeyVerificationResult.Mismatch -> {
            MismatchHostKeyDialog(
                verification = verification,
                isRu = isRu,
                onReplace = {
                    haptics.warning()
                    onReplaceMismatch(verification)
                },
                onCancel = {
                    haptics.tick()
                    onCancel()
                }
            )
        }

        HostKeyVerificationResult.Trusted -> Unit
    }
}

@Composable
private fun UnknownHostKeyDialog(
    verification: HostKeyVerificationResult.Unknown,
    isRu: Boolean,
    onTrust: () -> Unit,
    onCancel: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onCancel,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Security,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(IconSize)
            )
        },
        title = {
            Text(
                text = if (isRu) "Доверять ключу хоста?" else "Trust host key?",
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Text(
                    text = if (isRu) {
                        "Это первое подключение к данному серверу. Сверьте отпечаток SHA-256 перед сохранением."
                    } else {
                        "This is your first connection to this server. Verify the SHA-256 fingerprint before trusting it."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                HostIdentityCard(
                    host = verification.host,
                    port = verification.port,
                    algorithm = verification.algorithm,
                    isRu = isRu
                )

                FingerprintBlock(
                    label = if (isRu) "Отпечаток SHA-256" else "SHA-256 fingerprint",
                    fingerprint = verification.fingerprintSha256,
                    accentColor = MaterialTheme.colorScheme.primary
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onTrust,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = if (isRu) "Доверять и подключить" else "Trust & Connect",
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onCancel,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = if (isRu) "Отмена" else "Cancel",
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@Composable
private fun MismatchHostKeyDialog(
    verification: HostKeyVerificationResult.Mismatch,
    isRu: Boolean,
    onReplace: () -> Unit,
    onCancel: () -> Unit
) {
    val danger = PharosTheme.colors.danger
    var confirmedReplace by remember(verification) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onCancel,
        icon = {
            Icon(
                imageVector = Icons.Rounded.GppBad,
                contentDescription = null,
                tint = danger,
                modifier = Modifier.size(IconSize)
            )
        },
        title = {
            Text(
                text = if (isRu) "Ключ хоста изменился!" else "Host key changed!",
                color = danger,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(PharosCornerRadius.control),
                    color = danger.copy(alpha = TINT_ALPHA),
                    border = BorderStroke(BannerBorderWidth, danger.copy(alpha = BORDER_ALPHA))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(PharosSpacing.sm),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = danger,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .size(SmallIconSize)
                        )
                        Spacer(modifier = Modifier.width(PharosSpacing.xs))
                        Text(
                            text = if (isRu) {
                                "Внимание: возможна атака посредника (MITM) или переустановка сервера. Не продолжайте, если не подтвердили новый ключ у администратора."
                            } else {
                                "Warning: a man-in-the-middle (MITM) attack may be in progress, or the server was rebuilt. Do not continue unless you verified the new key."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                HostIdentityCard(
                    host = verification.host,
                    port = verification.port,
                    algorithm = verification.algorithm,
                    isRu = isRu
                )

                FingerprintBlock(
                    label = if (isRu) "ОЖИДАЕМЫЙ (сохранён)" else "EXPECTED (pinned)",
                    fingerprint = verification.expectedFingerprint,
                    accentColor = PharosTheme.colors.success
                )

                FingerprintBlock(
                    label = if (isRu) "ПОЛУЧЕННЫЙ (от сервера)" else "ACTUAL (presented)",
                    fingerprint = verification.actualFingerprint,
                    accentColor = danger
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                        .clip(RoundedCornerShape(PharosCornerRadius.chip))
                        .toggleable(
                            value = confirmedReplace,
                            role = Role.Checkbox,
                            onValueChange = { confirmedReplace = it }
                        )
                        .padding(vertical = PharosSpacing.xxs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = confirmedReplace,
                        onCheckedChange = null
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xs))
                    Text(
                        text = if (isRu) {
                            "Я проверил новый отпечаток и хочу заменить ключ"
                        } else {
                            "I verified the new fingerprint and want to replace the pin"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        },
        confirmButton = {
            // Safe action (Cancel) is primary; destructive pin replacement requires checkbox opt-in.
            Button(
                onClick = onCancel,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = if (isRu) "Отмена" else "Cancel",
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onReplace,
                enabled = confirmedReplace,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = danger
                ),
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = if (isRu) "Заменить ключ" else "Replace pin",
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@Composable
private fun HostIdentityCard(
    host: String,
    port: Int,
    algorithm: String,
    isRu: Boolean
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PharosCornerRadius.chip),
        color = PharosTheme.colors.surfaceSubtle,
        border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PharosSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            Text(
                text = "$host:$port",
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (isRu) "Алгоритм: $algorithm" else "Algorithm: $algorithm",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun FingerprintBlock(
    label: String,
    fingerprint: String,
    accentColor: Color
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = accentColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        SelectionContainer {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(PharosCornerRadius.chip))
                    .background(accentColor.copy(alpha = 0.08f))
                    .padding(PharosSpacing.xs)
            ) {
                Text(
                    text = fingerprint,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}
