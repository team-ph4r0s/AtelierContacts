package team.pharos.dialer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Call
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
import androidx.compose.ui.platform.LocalConfiguration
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

internal const val SPEED_DIAL_MIN_TOUCH_TARGET_DP = 48
internal const val SPEED_DIAL_SLOT_ROW_MIN_HEIGHT_DP = 60
internal const val SPEED_DIAL_PICKER_ITEM_CONTENT_TYPE = "speed_dial_picker_contact"
internal const val SPEED_DIAL_PICKER_EMPTY_CONTENT_TYPE = "speed_dial_picker_empty"

private const val SPEED_DIAL_PICKER_EMPTY_KEY = "speed_dial_picker_empty"
private val SpeedDialSlots = 1..9
private val SlotBadgeSize = 36.dp
private val SlotRowMinHeight = SPEED_DIAL_SLOT_ROW_MIN_HEIGHT_DP.dp
private val SlotIconSize = 20.dp
private val PickerAvatarSize = 38.dp
private val PickerMaxHeight = 320.dp
private val ControlShape = RoundedCornerShape(PharosCornerRadius.control)

internal data class SpeedDialSlotPresentation(
    val slot: Int,
    val isAssigned: Boolean,
    val title: String,
    val subtitle: String?
)

internal data class SpeedDialPickerEntry(
    val key: String,
    val displayName: String,
    val phoneNumber: String,
    val formattedPhone: String
)

internal fun speedDialSlotKey(slot: Int): String = "speed_dial_slot_$slot"

internal fun resolveSpeedDialSlotPresentation(
    slot: Int,
    entry: SpeedDialEntity?,
    emptySlotTitle: String,
    emptySlotHint: String
): SpeedDialSlotPresentation {
    val assignedNumber = entry?.phoneNumber?.trim()?.takeIf { it.isNotEmpty() }
    if (assignedNumber == null) {
        return SpeedDialSlotPresentation(
            slot = slot,
            isAssigned = false,
            title = emptySlotTitle,
            subtitle = emptySlotHint.trim().ifEmpty { null }
        )
    }
    val formattedPhone = PhoneNormalizer.format(assignedNumber)
    val assignedName = entry.displayName.trim()
    val hasDistinctName = assignedName.isNotEmpty() &&
        assignedName != formattedPhone &&
        assignedName != assignedNumber
    return SpeedDialSlotPresentation(
        slot = slot,
        isAssigned = true,
        title = if (hasDistinctName) assignedName else formattedPhone,
        subtitle = if (hasDistinctName) formattedPhone else null
    )
}

internal fun formatSpeedDialPhonePreview(rawInput: String): String? {
    val trimmed = rawInput.trim()
    if (trimmed.isEmpty()) return null
    val formatted = formatKeypadDisplay(trimmed)
    return formatted.takeIf { it.isNotEmpty() && it != trimmed }
}

internal fun buildSpeedDialPickerEntries(
    contacts: List<DialerContactInfo>
): List<SpeedDialPickerEntry> {
    if (contacts.isEmpty()) return emptyList()
    val seenKeys = HashMap<String, Int>()
    val entries = ArrayList<SpeedDialPickerEntry>()
    for (contact in contacts) {
        contact.phones.forEachIndexed { phoneIndex, rawPhone ->
            val trimmedPhone = rawPhone.trim()
            if (trimmedPhone.isEmpty()) return@forEachIndexed
            val formatted = PhoneNormalizer.format(trimmedPhone)
            val baseKey = "sd_${contact.contactId}_${phoneIndex}_$trimmedPhone"
            val occurrence = seenKeys.getOrDefault(baseKey, 0)
            seenKeys[baseKey] = occurrence + 1
            val uniqueKey = if (occurrence == 0) baseKey else "${baseKey}_dup$occurrence"
            entries.add(
                SpeedDialPickerEntry(
                    key = uniqueKey,
                    displayName = contact.displayName.trim().ifEmpty { formatted },
                    phoneNumber = trimmedPhone,
                    formattedPhone = formatted
                )
            )
        }
    }
    return entries
}

internal fun filterSpeedDialPickerEntries(
    entries: List<SpeedDialPickerEntry>,
    query: String
): List<SpeedDialPickerEntry> {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return entries
    val lower = trimmed.lowercase(Locale.getDefault())
    return entries.filter { item ->
        item.displayName.lowercase(Locale.getDefault()).contains(lower) ||
            item.formattedPhone.lowercase(Locale.getDefault()).contains(lower) ||
            matchesKeypadRuPhoneEquivalent(item.phoneNumber, trimmed)
    }
}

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
    val configuration = LocalConfiguration.current
    val isRu = remember(configuration) {
        Locale.getDefault().language.equals("ru", ignoreCase = true)
    }
    val emptySlotHint = remember(isRu) {
        if (isRu) "Нажмите, чтобы назначить" else "Tap to assign"
    }
    val assignActionLabel = remember(isRu) {
        if (isRu) "Назначить контакт" else "Assign contact"
    }
    val editActionLabel = remember(isRu) {
        if (isRu) "Изменить" else "Edit"
    }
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
                key(speedDialSlotKey(slot)) {
                    val assigned = slotsByNumber[slot]
                    SpeedDialSlotRow(
                        slot = slot,
                        entry = assigned,
                        emptySlotHint = emptySlotHint,
                        assignActionLabel = assignActionLabel,
                        editActionLabel = editActionLabel,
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
    emptySlotHint: String,
    assignActionLabel: String,
    editActionLabel: String,
    onClick: () -> Unit,
    onCallClick: () -> Unit
) {
    val slotDescription = stringResource(R.string.speed_dial_slot_label, slot)
    val emptySlotTitle = stringResource(R.string.speed_dial_empty_slot)
    val callLabel = stringResource(R.string.action_call)
    val presentation = remember(slot, entry, emptySlotTitle, emptySlotHint) {
        resolveSpeedDialSlotPresentation(
            slot = slot,
            entry = entry,
            emptySlotTitle = emptySlotTitle,
            emptySlotHint = emptySlotHint
        )
    }
    val isAssigned = presentation.isAssigned

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = SlotRowMinHeight)
            .clickable(
                role = Role.Button,
                onClickLabel = if (isAssigned) editActionLabel else assignActionLabel,
                onClick = onClick
            )
            .padding(
                start = PharosSpacing.md,
                end = PharosSpacing.xxs,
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
                .then(
                    if (!isAssigned) {
                        Modifier.border(
                            width = 1.dp,
                            color = PharosTheme.colors.hairline,
                            shape = CircleShape
                        )
                    } else {
                        Modifier
                    }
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
                text = presentation.title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isAssigned) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            val subtitle = presentation.subtitle
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = if (isAssigned) {
                        PharosTextStyles.tabularNumberCaption
                    } else {
                        MaterialTheme.typography.bodySmall
                    },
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
                    contentDescription = "$callLabel: ${presentation.title}",
                    tint = PharosTheme.colors.accentInk,
                    modifier = Modifier.size(SlotIconSize)
                )
            }
        } else {
            Box(
                modifier = Modifier.size(PharosSpacing.minTouchTarget),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    tint = PharosTheme.colors.accentInk,
                    modifier = Modifier.size(SlotIconSize)
                )
            }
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
    val phonePreview = remember(phoneInput) { formatSpeedDialPhonePreview(phoneInput) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(R.string.speed_dial_slot_label, slot),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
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
                OutlinedTextField(
                    value = phoneInput,
                    onValueChange = { phoneInput = it },
                    label = {
                        Text(
                            text = stringResource(R.string.speed_dial_number_label),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    supportingText = if (phonePreview != null) {
                        {
                            Text(
                                text = phonePreview,
                                style = PharosTextStyles.tabularNumberCaption,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        null
                    },
                    singleLine = true,
                    textStyle = PharosTextStyles.tabularNumberBody,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    shape = ControlShape,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = {
                        Text(
                            text = stringResource(R.string.speed_dial_name_label),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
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
                            .defaultMinSize(
                                minWidth = PharosSpacing.minTouchTarget,
                                minHeight = PharosSpacing.minTouchTarget
                            )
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
                            .defaultMinSize(
                                minWidth = PharosSpacing.minTouchTarget,
                                minHeight = PharosSpacing.minTouchTarget
                            )
                    ) {
                        Text(
                            text = stringResource(R.string.action_clear),
                            style = MaterialTheme.typography.labelLarge,
                            color = PharosTheme.colors.danger,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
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
                modifier = Modifier.defaultMinSize(
                    minWidth = PharosSpacing.minTouchTarget,
                    minHeight = PharosSpacing.minTouchTarget
                )
            ) {
                Text(
                    text = stringResource(R.string.action_save),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(
                    minWidth = PharosSpacing.minTouchTarget,
                    minHeight = PharosSpacing.minTouchTarget
                )
            ) {
                Text(
                    text = stringResource(R.string.action_cancel),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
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

@Composable
private fun SpeedDialContactPickerDialog(
    contacts: List<DialerContactInfo>,
    onSelect: (phoneNumber: String, displayName: String) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val allEntries = remember(contacts) {
        buildSpeedDialPickerEntries(contacts)
    }
    val filteredEntries = remember(allEntries, query) {
        filterSpeedDialPickerEntries(allEntries, query)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(R.string.speed_dial_pick_contact),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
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
                    if (filteredEntries.isEmpty()) {
                        item(
                            key = SPEED_DIAL_PICKER_EMPTY_KEY,
                            contentType = SPEED_DIAL_PICKER_EMPTY_CONTENT_TYPE
                        ) {
                            Text(
                                text = stringResource(R.string.keypad_no_matches),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = PharosSpacing.md)
                            )
                        }
                    } else {
                        itemsIndexed(
                            items = filteredEntries,
                            key = { _, item -> item.key },
                            contentType = { _, _ -> SPEED_DIAL_PICKER_ITEM_CONTENT_TYPE }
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
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(
                    minWidth = PharosSpacing.minTouchTarget,
                    minHeight = PharosSpacing.minTouchTarget
                )
            ) {
                Text(
                    text = stringResource(R.string.action_cancel),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}
