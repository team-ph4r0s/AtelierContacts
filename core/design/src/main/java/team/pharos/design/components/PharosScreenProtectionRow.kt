package team.pharos.design.components

import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import team.pharos.design.R
import team.pharos.design.haptics.rememberPharosHaptics

@Composable
fun PharosScreenProtectionRow(
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberPharosHaptics()

    PharosListRow(
        title = stringResource(R.string.pharos_settings_screen_protection_title),
        subtitle = stringResource(R.string.pharos_settings_screen_protection_desc),
        trailing = {
            Switch(
                checked = enabled,
                onCheckedChange = null
            )
        },
        modifier = modifier.toggleable(
            value = enabled,
            role = Role.Switch,
            onValueChange = { next ->
                haptics.tick()
                onCheckedChange(next)
            }
        )
    )
}
