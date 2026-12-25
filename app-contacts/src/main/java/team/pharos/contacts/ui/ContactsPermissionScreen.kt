package team.pharos.contacts.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import team.pharos.contacts.R
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.components.PharosPermissionState
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosSpacing

private val PrivacyIconSize = 22.dp
private val PrivacyRowSlotSpacing = 14.dp
private val PrivacyDividerIndent = PharosSpacing.md + PrivacyIconSize + PrivacyRowSlotSpacing

@Composable
fun ContactsPermissionScreen(
    status: ContactsPermissionStatus,
    onRequestPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val actionConfig = when (status) {
        ContactsPermissionStatus.PERMANENTLY_DENIED -> PermissionActionConfig(
            descriptionRes = R.string.permission_denied_permanent_desc,
            primaryLabelRes = R.string.permission_open_settings,
            onPrimary = onOpenAppSettings
        )

        ContactsPermissionStatus.DENIED_CAN_RETRY -> PermissionActionConfig(
            descriptionRes = R.string.permission_denied_retry_desc,
            primaryLabelRes = R.string.permission_grant_retry,
            onPrimary = onRequestPermission,
            secondaryLabelRes = R.string.permission_open_settings,
            onSecondary = onOpenAppSettings
        )

        ContactsPermissionStatus.NOT_REQUESTED,
        ContactsPermissionStatus.GRANTED -> PermissionActionConfig(
            descriptionRes = R.string.permission_desc,
            primaryLabelRes = R.string.permission_grant_action,
            onPrimary = onRequestPermission
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm, Alignment.CenterVertically)
    ) {
        PharosPermissionState(
            icon = Icons.Rounded.Contacts,
            title = stringResource(R.string.permission_title),
            description = stringResource(actionConfig.descriptionRes),
            grantLabel = stringResource(actionConfig.primaryLabelRes),
            onGrant = actionConfig.onPrimary,
            secondaryLabel = actionConfig.secondaryLabelRes?.let { stringResource(it) },
            onSecondary = actionConfig.onSecondary
        )

        Spacer(modifier = Modifier.height(PharosSpacing.xs))

        PharosGroupedSection(
            title = stringResource(R.string.permission_privacy_header),
            modifier = Modifier.fillMaxWidth()
        ) {
            PrivacyCommitmentRow(
                icon = Icons.Rounded.Lock,
                title = stringResource(R.string.permission_point_local_title),
                description = stringResource(R.string.permission_point_local_desc)
            )
            PharosInsetDivider(startIndent = PrivacyDividerIndent)
            PrivacyCommitmentRow(
                icon = Icons.Rounded.VisibilityOff,
                title = stringResource(R.string.permission_point_no_telemetry_title),
                description = stringResource(R.string.permission_point_no_telemetry_desc)
            )
            PharosInsetDivider(startIndent = PrivacyDividerIndent)
            PrivacyCommitmentRow(
                icon = Icons.Rounded.CloudOff,
                title = stringResource(R.string.permission_point_offline_title),
                description = stringResource(R.string.permission_point_offline_desc)
            )
        }
    }
}

@Composable
private fun PrivacyCommitmentRow(
    icon: ImageVector,
    title: String,
    description: String
) {
    PharosListRow(
        title = title,
        subtitle = description,
        singleLineTitle = false,
        leading = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = PharosTheme.colors.accentInk,
                modifier = Modifier.size(PrivacyIconSize)
            )
        }
    )
}

private data class PermissionActionConfig(
    val descriptionRes: Int,
    val primaryLabelRes: Int,
    val onPrimary: () -> Unit,
    val secondaryLabelRes: Int? = null,
    val onSecondary: (() -> Unit)? = null
)
