package team.pharos.dialer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import team.pharos.common.PhoneNormalizer
import team.pharos.design.chrome.PharosSearchBar
import team.pharos.design.components.PharosAvatar
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.dialer.R
import team.pharos.dialer.data.DialerContactInfo
import team.pharos.dialer.data.SpeedDialEntity

private val SpeedDialSlots = 1..9
private val SlotBadgeSize = 36.dp
private val SlotRowMinHeight = 60.dp
private val SlotIconSize = 20.dp
private val PickerAvatarSize = 38.dp
private val PickerMaxHeight = 320.dp
private val ControlShape = RoundedCornerShape(PharosCornerRadius.control)
private const val LARGE_FONT_SCALE_THRESHOLD = 1.3f

@Composable
fun SpeedDialSheetContent(
    speedDials: List<SpeedDialEntity>,
    contacts: List<DialerContactInfo>,
    onSaveSlot: (slot: Int, phoneNumber: String, displayName: String) -> Unit,
    onClearSlot: (slot: Int) -> Unit,
    onCallSlot: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberPharosHaptics()
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val slotsByNumber = remember(speedDials) { speedDials.associateBy { it.slot } }
    var editingSlot by remember { mutableStateOf<Int?>(null) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PharosSpacing.screenHorizontal)
            .padding(bottom = PharosSpacing.xl)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = PharosSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.speed_dial_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.action_close),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        PharosGroupedSection {
            SpeedDialSlots.forEachIndexed { index, slot ->
                val assigned = slotsByNumber[slot]
                SpeedDialSlotRow(
                    slot = slot,
                    entry = assigned,
                    onClick = {
                        haptics.tick()
                        editingSlot = slot
                    },
                    onCallClick = {
                        if (assigned != null && assigned.phoneNumber.isNotBlank()) {
                            onCallSlot(assigned.phoneNumber)
                        }
                    }
                )
                if (index < SpeedDialSlots.last - SpeedDialSlots.first) {
                    PharosInsetDivider(startIndent = 66.dp)
                }
            }
        }
    }

    val activeSlot = editingSlot
    if (activeSlot != null) {
        key(activeSlot) {
            SpeedDialSlotEditorDialog(
                slot = activeSlot,
                existing = slotsByNumber[activeSlot],
                contacts = contacts,
                onSave = { phoneNumber, displayName ->
                    onSaveSlot(activeSlot, phoneNumber, displayName)
                    editingSlot = null
                },
                onClear = {
                    onClearSlot(activeSlot)
                    editingSlot = null
                },
                onDismiss = { editingSlot = null }
            )
        }
    }
}

@Composable
private fun SpeedDialSlotRow(
    slot: Int,
    entry: SpeedDialEntity?,
    onClick: () -> Unit,
    onCallClick: () -> Unit
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val assignedNumber = entry?.phoneNumber?.takeIf { it.isNotBlank() }
    val isAssigned = assignedNumber != null
    val slotDescription = stringResource(R.string.speed_dial_slot_label, slot)
    val formattedPhone = remember(assignedNumber) {
        if (assignedNumber == null) "" else PhoneNormalizer.format(assignedNumber)
    }
    val assignedName = entry?.displayName?.trim().orEmpty()
    val displayTitle = when {
        !isAssigned -> stringResource(R.string.speed_dial_empty_slot)
        assignedName.isNotEmpty() -> assignedName
        else -> formattedPhone
    }
    val displaySubtitle = if (isAssigned && assignedName.isNotEmpty()) {
        formattedPhone
    } else {
        null
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = SlotRowMinHeight)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(
                start = PharosSpacing.md,
                end = if (isAssigned) PharosSpacing.xxs else PharosSpacing.md,
                top = PharosSpacing.xs,
                bottom = PharosSpacing.xs
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(SlotBadgeSize)
                .clip(CircleShape)
                .background(
                    if (isAssigned) PharosTheme.colors.accentSoft else PharosTheme.colors.surfaceSubtle
                )
                .semantics { contentDescription = slotDescription },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = slot.toString(),
                style = PharosTextStyles.tabularNumberBody.copy(fontWeight = FontWeight.SemiBold),
                color = if (isAssigned) {
                    PharosTheme.colors.accentInk
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                softWrap = false
            )
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = displayTitle,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isAssigned) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (!displaySubtitle.isNullOrBlank()) {
                Text(
                    text = displaySubtitle,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (isAssigned) {
            IconButton(
                onClick = onCallClick,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Call,
                    contentDescription = stringResource(R.string.action_call),
                    tint = PharosTheme.colors.accentInk,
                    modifier = Modifier.size(SlotIconSize)
                )
            }
        } else {
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(SlotIconSize)
            )
        }
    }
}

@Composable
private fun SpeedDialSlotEditorDialog(
    slot: Int,
    existing: SpeedDialEntity?,
    contacts: List<DialerContactInfo>,
    onSave: (phoneNumber: String, displayName: String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    var phoneInput by remember(slot) { mutableStateOf(existing?.phoneNumber.orEmpty()) }
    var nameInput by remember(slot) { mutableStateOf(existing?.displayName.orEmpty()) }
    var showContactPicker by remember(slot) { mutableStateOf(false) }

    val canSave = phoneInput.isNotBlank()
    val hasExisting = existing != null && existing.phoneNumber.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(R.string.speed_dial_slot_label, slot),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                OutlinedTextField(
                    value = phoneInput,
                    onValueChange = { phoneInput = it },
                    label = { Text(stringResource(R.string.speed_dial_number_label)) },
                    singleLine = true,
                    textStyle = PharosTextStyles.tabularNumberBody,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    shape = ControlShape,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text(stringResource(R.string.speed_dial_name_label)) },
                    singleLine = true,
                    shape = ControlShape,
                    modifier = Modifier.fillMaxWidth()
                )

                if (contacts.isNotEmpty()) {
                    OutlinedButton(
                        onClick = { showContactPicker = true },
                        shape = ControlShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PersonSearch,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(PharosSpacing.xs))
                        Text(
                            text = stringResource(R.string.speed_dial_pick_contact),
                            style = MaterialTheme.typography.labelLarge,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (hasExisting) {
                    TextButton(
                        onClick = onClear,
                        modifier = Modifier
                            .align(Alignment.Start)
                            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Text(
                            text = stringResource(R.string.action_clear),
                            style = MaterialTheme.typography.labelLarge,
                            color = PharosTheme.colors.danger
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmedPhone = phoneInput.trim()
                    if (trimmedPhone.isNotEmpty()) {
                        onSave(trimmedPhone, nameInput.trim())
                    }
                },
                enabled = canSave,
                shape = ControlShape,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )

    if (showContactPicker) {
        SpeedDialContactPickerDialog(
            contacts = contacts,
            onSelect = { phone, name ->
                phoneInput = phone
                nameInput = name
                showContactPicker = false
            },
            onDismiss = { showContactPicker = false }
        )
    }
}

private data class PickableContactPhone(
    val key: String,
    val displayName: String,
    val phoneNumber: String,
    val formattedPhone: String
)

@Composable
private fun SpeedDialContactPickerDialog(
    contacts: List<DialerContactInfo>,
    onSelect: (phoneNumber: String, displayName: String) -> Unit,
    onDismiss: () -> Unit
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    var query by remember { mutableStateOf("") }
    val allEntries = remember(contacts) {
        contacts.flatMap { contact ->
            contact.phones.mapIndexed { phoneIndex, phone ->
                val formatted = PhoneNormalizer.format(phone)
                PickableContactPhone(
                    key = "${contact.contactId}_${phoneIndex}_$phone",
                    displayName = contact.displayName.ifBlank { formatted },
                    phoneNumber = phone,
                    formattedPhone = formatted
                )
            }
        }
    }
    val filteredEntries = remember(allEntries, query) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            allEntries
        } else {
            val lower = trimmed.lowercase(Locale.getDefault())
            val digits = PhoneNormalizer.searchableDigits(trimmed)
            allEntries.filter { item ->
                item.displayName.lowercase(Locale.getDefault()).contains(lower) ||
                    item.formattedPhone.lowercase(Locale.getDefault()).contains(lower) ||
                    (digits.isNotEmpty() && PhoneNormalizer.searchableDigits(item.phoneNumber).contains(digits))
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(R.string.speed_dial_pick_contact),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                PharosSearchBar(
                    query = query,
                    onQueryChange = { query = it },
                    placeholder = stringResource(R.string.speed_dial_pick_contact),
                    clearContentDescription = stringResource(R.string.search_clear)
                )

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = PickerMaxHeight)
                ) {
                    itemsIndexed(
                        items = filteredEntries,
                        key = { _, item -> item.key }
                    ) { index, item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
                                .clickable(
                                    role = Role.Button,
                                    onClick = { onSelect(item.phoneNumber, item.displayName) }
                                )
                                .padding(vertical = PharosSpacing.xs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PharosAvatar(
                                name = item.displayName,
                                size = PickerAvatarSize
                            )
                            Spacer(modifier = Modifier.width(PharosSpacing.sm))
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = item.displayName,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = item.formattedPhone,
                                    style = PharosTextStyles.tabularNumberCaption,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (index < filteredEntries.lastIndex) {
                            PharosInsetDivider(startIndent = 50.dp)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
