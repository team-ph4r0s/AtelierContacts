package team.pharos.contacts.ui

import android.content.ContentResolver
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AddToHomeScreen
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import team.pharos.common.ContactFieldType
import team.pharos.common.ContactRecord
import team.pharos.common.DateTimeFormatters
import team.pharos.common.EmailEntry
import team.pharos.common.PhoneEntry
import team.pharos.common.PhoneNormalizer
import team.pharos.common.PostalAddressEntry
import team.pharos.contacts.R
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosAvatar
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles

private val HeroAvatarSize = 84.dp
private val LeadingIconSize = 22.dp
private val LeadingIconSlotSpacing = 14.dp
private val IconRowDividerIndent = 52.dp
private val QuickActionIconSize = 20.dp
private val QuickActionMinHeight = 64.dp
private val HairlineWidth = 0.5.dp
internal const val DETAIL_ACTION_MIN_TOUCH_TARGET_DP = 48
private const val DISABLED_ACTION_ALPHA = 0.42f
private const val MAX_CONTACT_PHOTO_PX = 384
private const val MAX_CONTACT_PHOTO_BYTES = 4 * 1024 * 1024
private const val MAX_PHOTO_CACHE_KB = 6 * 1024
private const val MAX_PLAUSIBLE_AGE_YEARS = 120
private val ControlShape = RoundedCornerShape(PharosCornerRadius.control)
private val TagShape = RoundedCornerShape(PharosCornerRadius.chip)

internal enum class ContactDetailQuickAction {
    CALL,
    SMS,
    NOTE,
    QR
}

internal data class ContactDetailQuickActionState(
    val action: ContactDetailQuickAction,
    val enabled: Boolean
)

internal fun buildDetailQuickActionStates(hasPhone: Boolean): List<ContactDetailQuickActionState> =
    listOf(
        ContactDetailQuickActionState(action = ContactDetailQuickAction.CALL, enabled = hasPhone),
        ContactDetailQuickActionState(action = ContactDetailQuickAction.SMS, enabled = hasPhone),
        ContactDetailQuickActionState(action = ContactDetailQuickAction.NOTE, enabled = true),
        ContactDetailQuickActionState(action = ContactDetailQuickAction.QR, enabled = true)
    )

internal fun formatDetailPhoneNumber(rawPhone: String): String =
    PhoneNormalizer.format(rawPhone)

@Composable
fun ContactDetailScreen(
    contact: ContactRecord,
    isBlocked: Boolean,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onCall: (String) -> Unit,
    onSms: (String) -> Unit,
    onEmail: (String) -> Unit,
    onOpenMap: (String) -> Unit,
    onOpenWebsite: (String) -> Unit,
    onCopy: (String, String) -> Unit,
    onToggleFavorite: () -> Unit,
    onShowQr: () -> Unit,
    onShareVCard: () -> Unit,
    onShareText: () -> Unit,
    onPinShortcut: () -> Unit,
    onPickRingtone: () -> Unit,
    onToggleBlock: () -> Unit,
    onDeleteToTrash: () -> Unit,
    modifier: Modifier = Modifier,
    onCreateNote: () -> Unit = {},
    onCreateCalendarEvent: (() -> Unit)? = null,
    onOpenCallRecordings: ((String) -> Unit)? = null
) {
    val haptics = rememberPharosHaptics()
    var showDeleteDialog by remember { mutableStateOf(false) }

    val unnamedLabel = stringResource(R.string.contacts_unnamed)
    val displayName = remember(contact.displayName, unnamedLabel) {
        contact.displayName.trim().ifBlank { unnamedLabel }
    }
    val heroSubtitle = remember(contact.organization, contact.title) {
        buildHeroSubtitle(contact.organization, contact.title)
    }
    val phones = remember(contact.phoneEntries, contact.phones) {
        contact.effectivePhones().filter { it.number.isNotBlank() }
    }
    val emails = remember(contact.emailEntries, contact.emails) {
        contact.effectiveEmails().filter { it.address.isNotBlank() }
    }
    val addresses = remember(contact.addresses) {
        contact.addresses.filter { it.formatted.isNotBlank() }
    }
    val websites = remember(contact.websites) {
        contact.websites.filter { it.isNotBlank() }
    }
    val groupsAndTags = remember(contact.groups, contact.tags) {
        collectGroupsAndTags(contact.groups, contact.tags)
    }
    val primaryPhone = remember(phones) {
        phones.firstOrNull { it.isPrimary }?.number ?: phones.firstOrNull()?.number
    }
    val birthdayText = remember(contact.birthday) { contact.birthday?.trim().orEmpty() }
    val trimmedNote = remember(contact.note) { contact.note.trim() }
    val heroPhoto = rememberContactPhotoBitmap(contact.photoUri)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        DetailTopBar(
            isFavorite = contact.favorite,
            isBlocked = isBlocked,
            primaryPhone = primaryPhone,
            onBack = onBack,
            onToggleFavorite = {
                haptics.tick()
                onToggleFavorite()
            },
            onEdit = onEdit,
            onShareVCard = onShareVCard,
            onShareText = onShareText,
            onCreateCalendarEvent = onCreateCalendarEvent,
            onOpenCallRecordings = onOpenCallRecordings,
            onPinShortcut = onPinShortcut,
            onPickRingtone = onPickRingtone,
            onToggleBlock = {
                haptics.tick()
                onToggleBlock()
            },
            onRequestDelete = { showDeleteDialog = true }
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PharosSpacing.screenHorizontal)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
        ) {
            if (isBlocked) {
                BlockedBanner()
            }

            DetailHero(
                name = displayName,
                subtitle = heroSubtitle,
                photo = heroPhoto,
                isFavorite = contact.favorite
            )

            DetailQuickActions(
                hasPhone = primaryPhone != null,
                onCall = { primaryPhone?.let(onCall) },
                onSms = { primaryPhone?.let(onSms) },
                onCreateNote = onCreateNote,
                onShowQr = onShowQr
            )

            if (phones.isNotEmpty()) {
                PhonesSection(
                    phones = phones,
                    onCall = onCall,
                    onSms = onSms,
                    onCopy = onCopy
                )
            }

            if (emails.isNotEmpty()) {
                EmailsSection(
                    emails = emails,
                    onEmail = onEmail,
                    onCopy = onCopy
                )
            }

            if (birthdayText.isNotEmpty()) {
                BirthdaySection(
                    rawBirthday = birthdayText,
                    onCopy = onCopy
                )
            }

            if (addresses.isNotEmpty()) {
                AddressesSection(
                    addresses = addresses,
                    onOpenMap = onOpenMap,
                    onCopy = onCopy
                )
            }

            if (websites.isNotEmpty()) {
                WebsitesSection(
                    websites = websites,
                    onOpenWebsite = onOpenWebsite,
                    onCopy = onCopy
                )
            }

            if (groupsAndTags.isNotEmpty()) {
                GroupsTagsSection(items = groupsAndTags)
            }

            if (trimmedNote.isNotEmpty()) {
                NotesSection(
                    note = trimmedNote,
                    onCopy = onCopy
                )
            }

            Spacer(modifier = Modifier.height(PharosSpacing.lg))
        }
    }

    if (showDeleteDialog) {
        DeleteContactDialog(
            onConfirm = {
                showDeleteDialog = false
                haptics.warning()
                onDeleteToTrash()
            },
            onDismiss = { showDeleteDialog = false }
        )
    }
}

@Composable
private fun DetailTopBar(
    isFavorite: Boolean,
    isBlocked: Boolean,
    primaryPhone: String?,
    onBack: () -> Unit,
    onToggleFavorite: () -> Unit,
    onEdit: () -> Unit,
    onShareVCard: () -> Unit,
    onShareText: () -> Unit,
    onCreateCalendarEvent: (() -> Unit)?,
    onOpenCallRecordings: ((String) -> Unit)?,
    onPinShortcut: () -> Unit,
    onPickRingtone: () -> Unit,
    onToggleBlock: () -> Unit,
    onRequestDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    PharosTopBar(
        title = "",
        onBack = onBack,
        backContentDescription = stringResource(R.string.detail_back),
        actions = {
            IconButton(
                onClick = onToggleFavorite,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                    contentDescription = stringResource(R.string.action_favorite),
                    tint = if (isFavorite) {
                        PharosTheme.colors.warning
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            IconButton(
                onClick = onEdit,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = stringResource(R.string.detail_edit),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }

            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.detail_more_options),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }

                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(R.string.detail_share_vcard),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onShareVCard()
                        }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(R.string.detail_share_text),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = { Icon(Icons.Rounded.Description, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onShareText()
                        }
                    )
                    HorizontalDivider(
                        thickness = HairlineWidth,
                        color = PharosTheme.colors.hairline
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(R.string.detail_pin_shortcut),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.AddToHomeScreen, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onPinShortcut()
                        }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(R.string.detail_ringtone),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = { Icon(Icons.Rounded.NotificationsNone, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onPickRingtone()
                        }
                    )
                    if (onCreateCalendarEvent != null || (onOpenCallRecordings != null && primaryPhone != null)) {
                        HorizontalDivider(
                            thickness = HairlineWidth,
                            color = PharosTheme.colors.hairline
                        )
                        if (onCreateCalendarEvent != null) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = stringResource(R.string.detail_create_calendar_event),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                leadingIcon = { Icon(Icons.Rounded.Event, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onCreateCalendarEvent()
                                }
                            )
                        }
                        if (onOpenCallRecordings != null && primaryPhone != null) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = stringResource(R.string.detail_call_recordings),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                leadingIcon = { Icon(Icons.Rounded.Mic, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onOpenCallRecordings(primaryPhone)
                                }
                            )
                        }
                    }
                    HorizontalDivider(
                        thickness = HairlineWidth,
                        color = PharosTheme.colors.hairline
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(
                                    if (isBlocked) R.string.detail_unblock_number else R.string.detail_block_number
                                ),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = { Icon(Icons.Rounded.Block, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onToggleBlock()
                        }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(R.string.action_delete),
                                color = PharosTheme.colors.danger,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = PharosTheme.colors.danger
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onRequestDelete()
                        }
                    )
                }
            }
        }
    )
}

@Composable
private fun BlockedBanner() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ControlShape)
            .background(PharosTheme.colors.surfaceSubtle)
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
    ) {
        Icon(
            imageVector = Icons.Rounded.Block,
            contentDescription = null,
            tint = PharosTheme.colors.danger,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = stringResource(R.string.detail_blocked_banner),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DetailHero(
    name: String,
    subtitle: String?,
    photo: ImageBitmap?,
    isFavorite: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = PharosSpacing.xs, bottom = PharosSpacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
    ) {
        PharosAvatar(
            name = name,
            size = HeroAvatarSize,
            photo = photo,
            isStarred = isFavorite
        )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs),
            modifier = Modifier.padding(horizontal = PharosSpacing.sm)
        ) {
            Text(
                text = name,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun DetailQuickActions(
    hasPhone: Boolean,
    onCall: () -> Unit,
    onSms: () -> Unit,
    onCreateNote: () -> Unit,
    onShowQr: () -> Unit
) {
    val haptics = rememberPharosHaptics()
    val actionStates = remember(hasPhone) {
        buildDetailQuickActionStates(hasPhone)
    }
    val callLabel = stringResource(R.string.action_call)
    val smsLabel = stringResource(R.string.action_message)
    val noteLabel = stringResource(R.string.editor_note_label)
    val qrLabel = stringResource(R.string.detail_qr)

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        actionStates.forEach { state ->
            when (state.action) {
                ContactDetailQuickAction.CALL -> DetailActionTile(
                    icon = Icons.Rounded.Call,
                    label = callLabel,
                    actionContentDescription = callLabel,
                    enabled = state.enabled,
                    emphasized = state.enabled,
                    onClick = {
                        haptics.tick()
                        onCall()
                    },
                    modifier = Modifier.weight(1f)
                )

                ContactDetailQuickAction.SMS -> DetailActionTile(
                    icon = Icons.Rounded.Sms,
                    label = smsLabel,
                    actionContentDescription = smsLabel,
                    enabled = state.enabled,
                    emphasized = false,
                    onClick = {
                        haptics.tick()
                        onSms()
                    },
                    modifier = Modifier.weight(1f)
                )

                ContactDetailQuickAction.NOTE -> DetailActionTile(
                    icon = Icons.Rounded.Description,
                    label = noteLabel,
                    actionContentDescription = noteLabel,
                    enabled = state.enabled,
                    emphasized = false,
                    onClick = {
                        haptics.tick()
                        onCreateNote()
                    },
                    modifier = Modifier.weight(1f)
                )

                ContactDetailQuickAction.QR -> DetailActionTile(
                    icon = Icons.Rounded.QrCode2,
                    label = qrLabel,
                    actionContentDescription = qrLabel,
                    enabled = state.enabled,
                    emphasized = false,
                    onClick = {
                        haptics.tick()
                        onShowQr()
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun DetailActionTile(
    icon: ImageVector,
    label: String,
    actionContentDescription: String,
    enabled: Boolean,
    emphasized: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = PharosTheme.colors
    val isDark = colors.isDark
    val hairline = colors.hairline
    val border = remember(isDark, hairline, emphasized) {
        if (!isDark && !emphasized) {
            BorderStroke(HairlineWidth, hairline)
        } else {
            null
        }
    }
    val containerColor = if (emphasized && enabled) {
        colors.accentSoft
    } else {
        MaterialTheme.colorScheme.surface
    }
    val iconTint = if (enabled) {
        colors.accentInk
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val labelColor = if (emphasized && enabled) {
        colors.accentInk
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .defaultMinSize(
                minWidth = PharosSpacing.minTouchTarget,
                minHeight = QuickActionMinHeight
            )
            .semantics(mergeDescendants = true) {
                contentDescription = actionContentDescription
            }
            .alpha(if (enabled) 1f else DISABLED_ACTION_ALPHA),
        shape = ControlShape,
        color = containerColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = border
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.xxs, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(QuickActionIconSize)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = labelColor,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PhonesSection(
    phones: List<PhoneEntry>,
    onCall: (String) -> Unit,
    onSms: (String) -> Unit,
    onCopy: (String, String) -> Unit
) {
    val sectionTitle = stringResource(R.string.detail_section_phones)
    val primaryLabel = stringResource(R.string.detail_primary_label)
    val callLabel = stringResource(R.string.action_call)
    val smsLabel = stringResource(R.string.action_message)

    PharosGroupedSection(title = sectionTitle) {
        phones.forEachIndexed { index, entry ->
            val formatted = remember(entry.number) { formatDetailPhoneNumber(entry.number) }
            val typeLabel = buildFieldSubtitle(
                typeLabel = fieldTypeLabel(entry.type, entry.label),
                isPrimary = entry.isPrimary,
                primaryLabel = primaryLabel
            )

            DetailIconRow(
                icon = Icons.Rounded.Call,
                title = formatted,
                titleStyle = PharosTextStyles.tabularNumberBody,
                subtitle = typeLabel,
                clickLabel = callLabel,
                onClick = { onCall(entry.number) },
                onLongClick = { onCopy(sectionTitle, entry.number) },
                trailing = {
                    IconButton(
                        onClick = { onSms(entry.number) },
                        modifier = Modifier.size(PharosSpacing.minTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Sms,
                            contentDescription = smsLabel,
                            tint = PharosTheme.colors.accentInk,
                            modifier = Modifier.size(QuickActionIconSize)
                        )
                    }
                }
            )

            if (index < phones.lastIndex) {
                PharosInsetDivider(startIndent = IconRowDividerIndent)
            }
        }
    }
}

@Composable
private fun EmailsSection(
    emails: List<EmailEntry>,
    onEmail: (String) -> Unit,
    onCopy: (String, String) -> Unit
) {
    val sectionTitle = stringResource(R.string.detail_section_emails)
    val primaryLabel = stringResource(R.string.detail_primary_label)
    val emailActionDescription = stringResource(R.string.detail_email_action)

    PharosGroupedSection(title = sectionTitle) {
        emails.forEachIndexed { index, entry ->
            val typeLabel = buildFieldSubtitle(
                typeLabel = fieldTypeLabel(entry.type, entry.label),
                isPrimary = entry.isPrimary,
                primaryLabel = primaryLabel
            )

            DetailIconRow(
                icon = Icons.Rounded.Email,
                title = entry.address.trim(),
                subtitle = typeLabel,
                onClick = { onEmail(entry.address) },
                onLongClick = { onCopy(sectionTitle, entry.address) },
                clickLabel = emailActionDescription
            )

            if (index < emails.lastIndex) {
                PharosInsetDivider(startIndent = IconRowDividerIndent)
            }
        }
    }
}

@Composable
private fun BirthdaySection(
    rawBirthday: String,
    onCopy: (String, String) -> Unit
) {
    val sectionTitle = stringResource(R.string.detail_section_birthday)
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) {
        if (configuration.locales.isEmpty) Locale.getDefault() else configuration.locales[0]
    }
    val today = remember { LocalDate.now() }

    val formattedDate = remember(rawBirthday, locale) {
        DateTimeFormatters.formatBirthday(rawBirthday, locale) ?: rawBirthday
    }
    val daysUntil = remember(rawBirthday, today) {
        DateTimeFormatters.daysUntilBirthday(rawBirthday, today)
    }
    val turningAge = remember(rawBirthday, today) {
        DateTimeFormatters.ageOnNextBirthday(rawBirthday, today)
            ?.takeIf { it in 1..MAX_PLAUSIBLE_AGE_YEARS }
    }
    val subtitle = daysUntil?.let { days ->
        val countdown = when (days) {
            0 -> stringResource(R.string.detail_birthday_today)
            1 -> stringResource(R.string.birthdays_tomorrow)
            else -> stringResource(R.string.birthdays_in_days, days)
        }
        if (turningAge != null) {
            "$countdown · ${stringResource(R.string.birthdays_turning_age, turningAge)}"
        } else {
            countdown
        }
    }

    PharosGroupedSection(title = sectionTitle) {
        DetailIconRow(
            icon = Icons.Rounded.Cake,
            title = formattedDate,
            subtitle = subtitle,
            onClick = null,
            onLongClick = { onCopy(sectionTitle, formattedDate) }
        )
    }
}

@Composable
private fun AddressesSection(
    addresses: List<PostalAddressEntry>,
    onOpenMap: (String) -> Unit,
    onCopy: (String, String) -> Unit
) {
    val sectionTitle = stringResource(R.string.detail_section_addresses)

    PharosGroupedSection(title = sectionTitle) {
        addresses.forEachIndexed { index, entry ->
            val typeLabel = fieldTypeLabel(entry.type, entry.label)

            DetailIconRow(
                icon = Icons.Rounded.LocationOn,
                title = entry.formatted.trim(),
                subtitle = typeLabel,
                maxTitleLines = 2,
                onClick = { onOpenMap(entry.formatted) },
                onLongClick = { onCopy(sectionTitle, entry.formatted) }
            )

            if (index < addresses.lastIndex) {
                PharosInsetDivider(startIndent = IconRowDividerIndent)
            }
        }
    }
}

@Composable
private fun WebsitesSection(
    websites: List<String>,
    onOpenWebsite: (String) -> Unit,
    onCopy: (String, String) -> Unit
) {
    val sectionTitle = stringResource(R.string.detail_section_websites)

    PharosGroupedSection(title = sectionTitle) {
        websites.forEachIndexed { index, rawUrl ->
            val trimmed = rawUrl.trim()

            DetailIconRow(
                icon = Icons.Rounded.Language,
                title = trimmed,
                maxTitleLines = 2,
                onClick = { onOpenWebsite(trimmed) },
                onLongClick = { onCopy(sectionTitle, trimmed) }
            )

            if (index < websites.lastIndex) {
                PharosInsetDivider(startIndent = IconRowDividerIndent)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupsTagsSection(items: List<String>) {
    PharosGroupedSection(title = stringResource(R.string.detail_section_groups)) {
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            items.forEach { label ->
                Box(
                    modifier = Modifier
                        .clip(TagShape)
                        .background(PharosTheme.colors.surfaceSubtle)
                        .padding(horizontal = PharosSpacing.sm, vertical = 6.dp)
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NotesSection(
    note: String,
    onCopy: (String, String) -> Unit
) {
    val sectionTitle = stringResource(R.string.detail_section_notes)
    val haptics = rememberPharosHaptics()
    var expanded by remember(note) { mutableStateOf(false) }
    var canExpand by remember(note) { mutableStateOf(false) }

    PharosGroupedSection(title = sectionTitle) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                .combinedClickable(
                    onClick = {
                        if (canExpand || expanded) {
                            expanded = !expanded
                        }
                    },
                    onLongClick = {
                        haptics.confirm()
                        onCopy(sectionTitle, note)
                    }
                )
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            contentAlignment = Alignment.CenterStart
        ) {
            SelectionContainer {
                if (expanded) {
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { layoutResult ->
                            canExpand = layoutResult.hasVisualOverflow
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DetailIconRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    titleStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    maxTitleLines: Int = 2,
    clickLabel: String? = null,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null
) {
    val haptics = rememberPharosHaptics()
    val interactionModifier = if (onClick != null || onLongClick != null) {
        Modifier.combinedClickable(
            role = if (onClick != null) Role.Button else null,
            onClickLabel = clickLabel,
            onClick = { onClick?.invoke() },
            onLongClick = if (onLongClick != null) {
                {
                    haptics.confirm()
                    onLongClick()
                }
            } else {
                null
            }
        )
    } else {
        Modifier
    }

    Row(
        modifier = interactionModifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .padding(
                start = PharosSpacing.md,
                end = if (trailing != null) PharosSpacing.xxs else PharosSpacing.md,
                top = 10.dp,
                bottom = 10.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(LeadingIconSize)
        )
        Spacer(modifier = Modifier.width(LeadingIconSlotSpacing))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = titleStyle,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = maxTitleLines,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (trailing != null) {
            Spacer(modifier = Modifier.width(PharosSpacing.xxs))
            trailing()
        }
    }
}

@Composable
private fun DeleteContactDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.detail_delete_title)) },
        text = { Text(stringResource(R.string.detail_delete_message)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = stringResource(R.string.action_delete),
                    color = PharosTheme.colors.danger
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
private fun fieldTypeLabel(type: ContactFieldType, customLabel: String?): String {
    val trimmedCustom = customLabel?.trim().orEmpty()
    if (trimmedCustom.isNotEmpty()) return trimmedCustom

    return when (type) {
        ContactFieldType.MOBILE -> stringResource(R.string.field_type_mobile)
        ContactFieldType.HOME -> stringResource(R.string.field_type_home)
        ContactFieldType.WORK -> stringResource(R.string.field_type_work)
        ContactFieldType.MAIN -> stringResource(R.string.field_type_main)
        ContactFieldType.OTHER -> stringResource(R.string.field_type_other)
    }
}

private fun buildFieldSubtitle(
    typeLabel: String,
    isPrimary: Boolean,
    primaryLabel: String
): String = if (isPrimary) "$typeLabel · $primaryLabel" else typeLabel

private fun buildHeroSubtitle(organization: String, title: String): String? {
    val parts = listOf(title.trim(), organization.trim()).filter { it.isNotEmpty() }
    return if (parts.isEmpty()) null else parts.joinToString(" · ")
}

private fun collectGroupsAndTags(groups: Set<String>, tags: Set<String>): List<String> =
    (groups + tags)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .sortedBy { it.lowercase(Locale.ROOT) }

private data class CachedContactPhoto(
    val image: ImageBitmap,
    val sizeKb: Int
)

private val ContactPhotoCache = object : LruCache<String, CachedContactPhoto>(MAX_PHOTO_CACHE_KB) {
    override fun sizeOf(key: String, value: CachedContactPhoto): Int = value.sizeKb
}

@Composable
internal fun rememberContactPhotoBitmap(photoUri: String?): ImageBitmap? {
    val context = LocalContext.current
    val normalizedUri = photoUri?.trim()?.takeIf(String::isNotEmpty) ?: return null
    val cached = remember(normalizedUri) { ContactPhotoCache.get(normalizedUri)?.image }
    var image by remember(normalizedUri) { mutableStateOf(cached) }

    LaunchedEffect(normalizedUri) {
        if (image != null) return@LaunchedEffect
        val loaded = loadContactPhotoBitmap(context.contentResolver, normalizedUri)
        if (loaded != null) {
            ContactPhotoCache.put(normalizedUri, loaded)
            image = loaded.image
        }
    }
    return image
}

private suspend fun loadContactPhotoBitmap(
    resolver: ContentResolver,
    uriString: String
): CachedContactPhoto? = withContext(Dispatchers.IO) {
    val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return@withContext null
    val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return@withContext null
    if (scheme != ContentResolver.SCHEME_CONTENT && scheme != ContentResolver.SCHEME_FILE) {
        return@withContext null
    }
    val bytes = runCatching {
        resolver.openInputStream(uri)?.use { stream ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read <= 0) break
                total += read
                if (total > MAX_CONTACT_PHOTO_BYTES) return@use null
                output.write(buffer, 0, read)
            }
            output.toByteArray().takeIf { it.isNotEmpty() }
        }
    }.getOrNull() ?: return@withContext null

    val bitmap = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

        var sampleSize = 1
        while (
            bounds.outWidth / sampleSize > MAX_CONTACT_PHOTO_PX * 2 ||
            bounds.outHeight / sampleSize > MAX_CONTACT_PHOTO_PX * 2
        ) {
            sampleSize *= 2
        }
        val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)
    }.getOrNull() ?: return@withContext null

    val sizeKb = (bitmap.allocationByteCount / 1024).coerceAtLeast(1)
    CachedContactPhoto(image = bitmap.asImageBitmap(), sizeKb = sizeKb)
}
