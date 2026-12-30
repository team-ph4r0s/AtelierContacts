package team.pharos.contacts.ui

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import team.pharos.common.ContactFieldType
import team.pharos.common.ContactRecord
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

internal const val EDITOR_MIN_TOUCH_TARGET_DP = 48
internal const val EDITOR_SAVE_DEBOUNCE_MS = 800L

private val EditorAvatarSize = 96.dp
private val PhotoBadgeSize = 32.dp
private val FieldShape = RoundedCornerShape(PharosCornerRadius.control)
private const val MAX_PHOTO_DIMENSION_PX = 512
private const val MAX_PHOTO_RAW_BYTES = 16 * 1024 * 1024
private const val JPEG_QUALITY = 85
private const val NOTE_MIN_LINES = 3
private const val NOTE_MAX_LINES = 8
private const val ADDRESS_MAX_LINES = 3
private const val INITIAL_ROW_ID = 1L
private const val TABULAR_NUMBERS = "tnum"

internal enum class EditorValidationResult {
    VALID,
    MISSING_IDENTITY
}

internal enum class EditorExitAction {
    IGNORE_IN_FLIGHT,
    CONFIRM_DISCARD,
    CLOSE_IMMEDIATELY
}

/**
 * Pure-JVM rapid-tap and double-save guard preventing duplicate contact creation
 * when Save is tapped multiple times in quick succession or while a save is already in flight.
 */
internal class ContactEditorSaveGuard(
    private val debounceMs: Long = EDITOR_SAVE_DEBOUNCE_MS,
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    private val lock = Any()

    @Volatile
    private var inFlight: Boolean = false
    private var hasAccepted: Boolean = false
    private var lastAcceptedAtMs: Long = 0L

    val isSubmitting: Boolean
        get() = inFlight

    fun tryAcquire(): Boolean = synchronized(lock) {
        if (inFlight) return false
        val now = clockMs()
        if (hasAccepted) {
            val elapsed = now - lastAcceptedAtMs
            if (elapsed in 0L until debounceMs) {
                return false
            }
        }
        inFlight = true
        hasAccepted = true
        lastAcceptedAtMs = now
        true
    }

    fun release() = synchronized(lock) {
        inFlight = false
    }

    fun reset() = synchronized(lock) {
        inFlight = false
        hasAccepted = false
        lastAcceptedAtMs = 0L
    }
}

internal fun validateEditorContactInput(
    displayName: String,
    phoneNumbers: List<String>,
    emailAddresses: List<String>
): EditorValidationResult {
    val hasName = displayName.isNotBlank()
    val hasPhone = phoneNumbers.any { it.isNotBlank() }
    val hasEmail = emailAddresses.any { it.isNotBlank() }
    return if (hasName || hasPhone || hasEmail) {
        EditorValidationResult.VALID
    } else {
        EditorValidationResult.MISSING_IDENTITY
    }
}

internal fun resolveEditorExitAction(
    isDirty: Boolean,
    isSubmitting: Boolean
): EditorExitAction = when {
    isSubmitting -> EditorExitAction.IGNORE_IN_FLIGHT
    isDirty -> EditorExitAction.CONFIRM_DISCARD
    else -> EditorExitAction.CLOSE_IMMEDIATELY
}

internal fun formatEditorPhonePreview(
    raw: String,
    defaultRegion: String = "RU"
): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty() || PhoneNormalizer.isShortOrServiceCode(trimmed)) return null
    val formatted = PhoneNormalizer.format(trimmed, defaultRegion).trim()
    if (formatted.isEmpty() || formatted == trimmed) return null
    return formatted
}

internal fun formatEditorPhoneHintLabel(
    formattedPhone: String,
    isRussian: Boolean = Locale.getDefault().language == "ru"
): String {
    val cleaned = formattedPhone.trim()
    if (cleaned.isEmpty()) return ""
    val prefix = if (isRussian) "Формат: " else "Formatted: "
    return "$prefix$cleaned"
}

internal fun hasUnsavedEditorChanges(
    initialContact: ContactRecord?,
    displayName: String,
    organization: String,
    jobTitle: String,
    birthday: String?,
    note: String,
    favorite: Boolean,
    phones: List<PhoneEntry>,
    emails: List<EmailEntry>,
    addresses: List<PostalAddressEntry>,
    websites: List<String>,
    groups: List<String>,
    draftGroup: String = "",
    hasPendingPhoto: Boolean = false,
    photoRemoved: Boolean = false
): Boolean {
    val snapshot = EditorSnapshot.fromContact(initialContact)
    val effectivePhotoRemoved = photoRemoved && !initialContact?.photoUri.isNullOrBlank()
    val normalizedBirthday = birthday?.trim()?.takeIf { it.isNotEmpty() }
    val snapshotBirthday = snapshot.birthday?.trim()?.takeIf { it.isNotEmpty() }
    return hasPendingPhoto ||
        effectivePhotoRemoved ||
        draftGroup.isNotBlank() ||
        displayName != snapshot.displayName ||
        organization != snapshot.organization ||
        jobTitle != snapshot.jobTitle ||
        normalizedBirthday != snapshotBirthday ||
        note != snapshot.note ||
        favorite != snapshot.favorite ||
        normalizePhoneEntries(phones) != normalizePhoneRows(snapshot.phones) ||
        normalizeEmailEntries(emails) != normalizeEmailRows(snapshot.emails) ||
        normalizeAddressEntries(addresses) != normalizeAddressRows(snapshot.addresses) ||
        normalizeWebsiteUrls(websites) != normalizeWebsiteRows(snapshot.websites) ||
        normalizeGroupSet(groups) != normalizeGroupSet(snapshot.groups)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactEditorScreen(
    initialContact: ContactRecord?,
    onSave: (contact: ContactRecord, photoBytes: ByteArray?, removePhoto: Boolean) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    sessionKey: Any? = initialContact,
    availableGroups: List<String> = emptyList(),
    canWriteContacts: Boolean = true,
    onRequestWritePermission: () -> Unit = {}
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val isRussian = remember(configuration) {
        val locale = if (configuration.locales.isEmpty) {
            Locale.getDefault()
        } else {
            configuration.locales[0]
        }
        locale.language.equals("ru", ignoreCase = true)
    }
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val haptics = rememberPharosHaptics()
    val isEditing = initialContact != null && initialContact.id > 0L

    val initialSnapshot = remember(sessionKey) {
        EditorSnapshot.fromContact(initialContact)
    }
    val saveGuard = remember(sessionKey) {
        ContactEditorSaveGuard()
    }

    var nextRowId by rememberSaveable(sessionKey) {
        mutableLongStateOf(
            INITIAL_ROW_ID +
                initialSnapshot.phones.size +
                initialSnapshot.emails.size +
                initialSnapshot.addresses.size +
                initialSnapshot.websites.size +
                4L
        )
    }

    var displayName by rememberSaveable(sessionKey) { mutableStateOf(initialSnapshot.displayName) }
    var organization by rememberSaveable(sessionKey) { mutableStateOf(initialSnapshot.organization) }
    var jobTitle by rememberSaveable(sessionKey) { mutableStateOf(initialSnapshot.jobTitle) }
    var birthday by rememberSaveable(sessionKey) { mutableStateOf(initialSnapshot.birthday) }
    var note by rememberSaveable(sessionKey) { mutableStateOf(initialSnapshot.note) }
    var favorite by rememberSaveable(sessionKey) { mutableStateOf(initialSnapshot.favorite) }

    var phones by rememberSaveable(sessionKey, stateSaver = PhoneRowsSaver) {
        mutableStateOf(
            initialSnapshot.phones.ifEmpty {
                listOf(EditablePhoneRow(id = 1L, number = "", type = ContactFieldType.MOBILE))
            }
        )
    }
    var emails by rememberSaveable(sessionKey, stateSaver = EmailRowsSaver) {
        mutableStateOf(
            initialSnapshot.emails.ifEmpty {
                listOf(EditableEmailRow(id = 2L, address = "", type = ContactFieldType.HOME))
            }
        )
    }
    var addresses by rememberSaveable(sessionKey, stateSaver = AddressRowsSaver) {
        mutableStateOf(initialSnapshot.addresses)
    }
    var websites by rememberSaveable(sessionKey, stateSaver = WebsiteRowsSaver) {
        mutableStateOf(initialSnapshot.websites)
    }
    var groups by rememberSaveable(sessionKey, stateSaver = StringListSaver) {
        mutableStateOf(initialSnapshot.groups)
    }
    var newGroupDraft by rememberSaveable(sessionKey) { mutableStateOf("") }

    var photoPreview by remember(sessionKey) { mutableStateOf<ImageBitmap?>(null) }
    var pendingPhotoBytes by remember(sessionKey) { mutableStateOf<ByteArray?>(null) }
    var photoRemoved by rememberSaveable(sessionKey) { mutableStateOf(false) }
    var isProcessingPhoto by remember(sessionKey) { mutableStateOf(false) }
    var isSubmitting by rememberSaveable(sessionKey) { mutableStateOf(false) }

    var showValidationError by rememberSaveable(sessionKey) { mutableStateOf(false) }
    var showDiscardDialog by rememberSaveable(sessionKey) { mutableStateOf(false) }
    var showDatePicker by rememberSaveable(sessionKey) { mutableStateOf(false) }

    LaunchedEffect(sessionKey, initialContact?.photoUri) {
        val uriString = initialContact?.photoUri?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        val loaded = loadPreviewBitmapFromUri(context.contentResolver, uriString)
        if (!photoRemoved && pendingPhotoBytes == null && loaded != null) {
            photoPreview = loaded
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isProcessingPhoto = true
            val processed = decodeAndCompressPhoto(context.contentResolver, uri)
            if (processed != null) {
                photoPreview = processed.preview
                pendingPhotoBytes = processed.jpegBytes
                photoRemoved = false
            }
            isProcessingPhoto = false
        }
    }

    val isDirty = remember(
        initialContact,
        displayName,
        organization,
        jobTitle,
        birthday,
        note,
        favorite,
        phones,
        emails,
        addresses,
        websites,
        groups,
        newGroupDraft,
        pendingPhotoBytes,
        photoRemoved
    ) {
        hasUnsavedEditorChanges(
            initialContact = initialContact,
            displayName = displayName,
            organization = organization,
            jobTitle = jobTitle,
            birthday = birthday,
            note = note,
            favorite = favorite,
            phones = normalizePhoneRows(phones),
            emails = normalizeEmailRows(emails),
            addresses = normalizeAddressRows(addresses),
            websites = normalizeWebsiteRows(websites),
            groups = groups,
            draftGroup = newGroupDraft,
            hasPendingPhoto = pendingPhotoBytes != null,
            photoRemoved = photoRemoved
        )
    }

    val attemptCancel = {
        when (resolveEditorExitAction(isDirty = isDirty, isSubmitting = isSubmitting)) {
            EditorExitAction.IGNORE_IN_FLIGHT -> Unit
            EditorExitAction.CONFIRM_DISCARD -> showDiscardDialog = true
            EditorExitAction.CLOSE_IMMEDIATELY -> onCancel()
        }
    }

    BackHandler(enabled = isDirty || isSubmitting) {
        attemptCancel()
    }

    fun attemptSave() {
        if (isSubmitting || isProcessingPhoto || saveGuard.isSubmitting) return
        if (!canWriteContacts) {
            onRequestWritePermission()
            return
        }
        val validation = validateEditorContactInput(
            displayName = displayName,
            phoneNumbers = phones.map { it.number },
            emailAddresses = emails.map { it.address }
        )
        if (validation != EditorValidationResult.VALID) {
            showValidationError = true
            haptics.warning()
            scope.launch { scrollState.animateScrollTo(0) }
            return
        }
        if (!saveGuard.tryAcquire()) return

        val trimmedName = displayName.trim()
        val cleanedPhones = normalizePhoneRows(phones)
        val cleanedEmails = normalizeEmailRows(emails)
        showValidationError = false
        isSubmitting = true
        val cleanedAddresses = normalizeAddressRows(addresses)
        val cleanedWebsites = normalizeWebsiteRows(websites)
        val shouldRemovePhoto = photoRemoved &&
            pendingPhotoBytes == null &&
            !initialContact?.photoUri.isNullOrBlank()
        val resolvedPhotoUri = when {
            photoRemoved -> null
            else -> initialContact?.photoUri
        }
        val cleanedGroups = groups
            .map(String::trim)
            .filter(String::isNotEmpty)
            .distinctBy { it.lowercase(Locale.ROOT) }
            .toSet()
        val savedContact = ContactRecord(
            id = initialContact?.id ?: 0L,
            displayName = trimmedName,
            phones = cleanedPhones.map { it.number },
            emails = cleanedEmails.map { it.address },
            note = note.trim(),
            organization = organization.trim(),
            title = jobTitle.trim(),
            birthday = birthday?.trim()?.takeIf { it.isNotEmpty() },
            favorite = favorite,
            tags = initialContact?.tags ?: emptySet(),
            rawContactId = initialContact?.rawContactId,
            lookupKey = initialContact?.lookupKey,
            accountName = initialContact?.accountName,
            accountType = initialContact?.accountType,
            photoUri = resolvedPhotoUri,
            ringtoneUri = initialContact?.ringtoneUri,
            addresses = cleanedAddresses,
            websites = cleanedWebsites,
            groups = cleanedGroups,
            phoneEntries = cleanedPhones,
            emailEntries = cleanedEmails
        )
        haptics.confirm()
        onSave(savedContact, pendingPhotoBytes, shouldRemovePhoto)
    }

    val hasExistingPhoto = photoPreview != null || (!photoRemoved && !initialContact?.photoUri.isNullOrBlank())

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PharosTopBar(
            title = stringResource(
                if (isEditing) R.string.editor_title_edit else R.string.editor_title_new
            ),
            onBack = attemptCancel,
            backContentDescription = stringResource(R.string.action_close),
            showBottomHairline = true,
            actions = {
                val saveEnabled = !isProcessingPhoto && !isSubmitting
                TextButton(
                    onClick = ::attemptSave,
                    enabled = saveEnabled,
                    modifier = Modifier
                        .padding(end = PharosSpacing.xs)
                        .defaultMinSize(
                            minWidth = PharosSpacing.minTouchTarget,
                            minHeight = PharosSpacing.minTouchTarget
                        )
                ) {
                    Text(
                        text = stringResource(R.string.editor_save),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = if (saveEnabled) {
                            PharosTheme.colors.accentInk
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(scrollState)
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.md),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
        ) {
            EditorPhotoHeader(
                displayName = displayName,
                photoPreview = photoPreview,
                isFavorite = favorite,
                hasPhoto = hasExistingPhoto,
                isProcessing = isProcessingPhoto,
                isSubmitting = isSubmitting,
                onPickPhoto = { photoPickerLauncher.launch("image/*") },
                onRemovePhoto = {
                    photoPreview = null
                    pendingPhotoBytes = null
                    photoRemoved = !initialContact?.photoUri.isNullOrBlank()
                }
            )

            if (showValidationError) {
                EditorValidationBanner(
                    message = stringResource(R.string.editor_validation_empty)
                )
            }

            PharosGroupedSection(
                title = stringResource(R.string.editor_section_identity)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(PharosSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
                ) {
                    OutlinedTextField(
                        value = displayName,
                        onValueChange = { updated ->
                            displayName = updated
                            if (showValidationError && updated.isNotBlank()) {
                                showValidationError = false
                            }
                        },
                        enabled = !isSubmitting,
                        label = {
                            Text(
                                text = stringResource(R.string.editor_name_label),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        singleLine = true,
                        isError = showValidationError,
                        supportingText = if (showValidationError) {
                            {
                                Text(
                                    text = stringResource(R.string.editor_validation_empty),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            null
                        },
                        shape = FieldShape,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Words,
                            imeAction = ImeAction.Next
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(
                                minWidth = PharosSpacing.minTouchTarget,
                                minHeight = PharosSpacing.minTouchTarget
                            )
                            .clickable(enabled = !isSubmitting, role = Role.Switch) {
                                favorite = !favorite
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = PharosSpacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
                        ) {
                            Icon(
                                imageVector = if (favorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                contentDescription = null,
                                tint = if (favorite) {
                                    PharosTheme.colors.warning
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            Text(
                                text = stringResource(R.string.action_favorite),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(
                            checked = favorite,
                            onCheckedChange = { if (!isSubmitting) favorite = it },
                            enabled = !isSubmitting
                        )
                    }
                }
            }

            PharosGroupedSection(
                title = stringResource(R.string.editor_phone_label)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    phones.forEachIndexed { index, row ->
                        if (index > 0) {
                            PharosInsetDivider(startIndent = PharosSpacing.md, endIndent = PharosSpacing.md)
                        }
                        PhoneEntryEditorRow(
                            row = row,
                            enabled = !isSubmitting,
                            isRussian = isRussian,
                            onValueChange = { updatedNumber ->
                                phones = phones.map { item ->
                                    if (item.id == row.id) item.copy(number = updatedNumber) else item
                                }
                                if (showValidationError && updatedNumber.isNotBlank()) {
                                    showValidationError = false
                                }
                            },
                            onTypeChange = { newType ->
                                phones = phones.map { item ->
                                    if (item.id == row.id) item.copy(type = newType, label = null) else item
                                }
                            },
                            onTogglePrimary = {
                                val nextPrimary = !row.isPrimary
                                phones = phones.map { item ->
                                    item.copy(isPrimary = item.id == row.id && nextPrimary)
                                }
                            },
                            onRemove = {
                                phones = phones.filterNot { it.id == row.id }
                            }
                        )
                    }
                    if (phones.isNotEmpty()) {
                        PharosInsetDivider(startIndent = PharosSpacing.md, endIndent = PharosSpacing.md)
                    }
                    AddFieldRowButton(
                        label = stringResource(R.string.editor_add_phone),
                        enabled = !isSubmitting,
                        onClick = {
                            val assignedId = nextRowId++
                            phones = phones + EditablePhoneRow(
                                id = assignedId,
                                number = "",
                                type = ContactFieldType.MOBILE
                            )
                        }
                    )
                }
            }

            PharosGroupedSection(
                title = stringResource(R.string.editor_email_label)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    emails.forEachIndexed { index, row ->
                        if (index > 0) {
                            PharosInsetDivider(startIndent = PharosSpacing.md, endIndent = PharosSpacing.md)
                        }
                        EmailEntryEditorRow(
                            row = row,
                            enabled = !isSubmitting,
                            onValueChange = { updatedAddress ->
                                emails = emails.map { item ->
                                    if (item.id == row.id) item.copy(address = updatedAddress) else item
                                }
                                if (showValidationError && updatedAddress.isNotBlank()) {
                                    showValidationError = false
                                }
                            },
                            onTypeChange = { newType ->
                                emails = emails.map { item ->
                                    if (item.id == row.id) item.copy(type = newType, label = null) else item
                                }
                            },
                            onTogglePrimary = {
                                val nextPrimary = !row.isPrimary
                                emails = emails.map { item ->
                                    item.copy(isPrimary = item.id == row.id && nextPrimary)
                                }
                            },
                            onRemove = {
                                emails = emails.filterNot { it.id == row.id }
                            }
                        )
                    }
                    if (emails.isNotEmpty()) {
                        PharosInsetDivider(startIndent = PharosSpacing.md, endIndent = PharosSpacing.md)
                    }
                    AddFieldRowButton(
                        label = stringResource(R.string.editor_add_email),
                        enabled = !isSubmitting,
                        onClick = {
                            val assignedId = nextRowId++
                            emails = emails + EditableEmailRow(
                                id = assignedId,
                                address = "",
                                type = ContactFieldType.HOME
                            )
                        }
                    )
                }
            }

            PharosGroupedSection(
                title = stringResource(R.string.editor_section_work)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(PharosSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
                ) {
                    OutlinedTextField(
                        value = organization,
                        onValueChange = { organization = it },
                        enabled = !isSubmitting,
                        label = {
                            Text(
                                text = stringResource(R.string.editor_org_label),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        singleLine = true,
                        shape = FieldShape,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Words,
                            imeAction = ImeAction.Next
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = jobTitle,
                        onValueChange = { jobTitle = it },
                        enabled = !isSubmitting,
                        label = {
                            Text(
                                text = stringResource(R.string.editor_job_title_label),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        singleLine = true,
                        shape = FieldShape,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Words,
                            imeAction = ImeAction.Next
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            PharosGroupedSection(
                title = stringResource(R.string.editor_section_more)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = PharosSpacing.xs)
                ) {
                    BirthdayEditorRow(
                        birthday = birthday,
                        enabled = !isSubmitting,
                        onPickClick = { showDatePicker = true },
                        onClearClick = { birthday = null }
                    )

                    PharosInsetDivider(startIndent = PharosSpacing.md, endIndent = PharosSpacing.md)

                    addresses.forEachIndexed { index, row ->
                        if (index > 0) {
                            PharosInsetDivider(startIndent = PharosSpacing.md, endIndent = PharosSpacing.md)
                        }
                        AddressEntryEditorRow(
                            row = row,
                            enabled = !isSubmitting,
                            onValueChange = { updatedText ->
                                addresses = addresses.map { item ->
                                    if (item.id == row.id) item.copy(formatted = updatedText) else item
                                }
                            },
                            onTypeChange = { newType ->
                                addresses = addresses.map { item ->
                                    if (item.id == row.id) item.copy(type = newType, label = null) else item
                                }
                            },
                            onRemove = {
                                addresses = addresses.filterNot { it.id == row.id }
                            }
                        )
                    }
                    AddFieldRowButton(
                        label = stringResource(R.string.editor_add_address),
                        enabled = !isSubmitting,
                        onClick = {
                            val assignedId = nextRowId++
                            addresses = addresses + EditableAddressRow(
                                id = assignedId,
                                formatted = "",
                                type = ContactFieldType.HOME
                            )
                        }
                    )

                    PharosInsetDivider(startIndent = PharosSpacing.md, endIndent = PharosSpacing.md)

                    websites.forEachIndexed { index, row ->
                        if (index > 0) {
                            PharosInsetDivider(startIndent = PharosSpacing.md, endIndent = PharosSpacing.md)
                        }
                        WebsiteEntryEditorRow(
                            row = row,
                            enabled = !isSubmitting,
                            onValueChange = { updatedUrl ->
                                websites = websites.map { item ->
                                    if (item.id == row.id) item.copy(url = updatedUrl) else item
                                }
                            },
                            onRemove = {
                                websites = websites.filterNot { it.id == row.id }
                            }
                        )
                    }
                    AddFieldRowButton(
                        label = stringResource(R.string.editor_add_website),
                        enabled = !isSubmitting,
                        onClick = {
                            val assignedId = nextRowId++
                            websites = websites + EditableWebsiteRow(id = assignedId, url = "")
                        }
                    )

                    PharosInsetDivider(startIndent = PharosSpacing.md, endIndent = PharosSpacing.md)

                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        enabled = !isSubmitting,
                        label = {
                            Text(
                                text = stringResource(R.string.editor_note_label),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        minLines = NOTE_MIN_LINES,
                        maxLines = NOTE_MAX_LINES,
                        shape = FieldShape,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm)
                    )
                }
            }

            PharosGroupedSection(
                title = stringResource(R.string.detail_section_groups)
            ) {
                GroupsEditorSection(
                    selectedGroups = groups,
                    availableGroups = availableGroups,
                    draftGroup = newGroupDraft,
                    enabled = !isSubmitting,
                    isRussian = isRussian,
                    onDraftGroupChange = { newGroupDraft = it },
                    onAddGroup = { rawTitle ->
                        val cleaned = rawTitle.trim()
                        if (cleaned.isEmpty()) return@GroupsEditorSection
                        val exists = groups.any { it.equals(cleaned, ignoreCase = true) }
                        if (!exists) {
                            groups = groups + cleaned
                        }
                        if (rawTitle == newGroupDraft) {
                            newGroupDraft = ""
                        }
                    },
                    onRemoveGroup = { title ->
                        groups = groups.filterNot { it.equals(title, ignoreCase = true) }
                    }
                )
            }

            Spacer(modifier = Modifier.height(PharosSpacing.lg))
        }
    }

    if (showDatePicker) {
        val initialMillis = remember(birthday) { parseIsoDateToUtcMillis(birthday) }
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val selectedMillis = datePickerState.selectedDateMillis
                        if (selectedMillis != null) {
                            birthday = formatUtcMillisToIsoDate(selectedMillis)
                        }
                        showDatePicker = false
                    },
                    modifier = Modifier.defaultMinSize(
                        minWidth = PharosSpacing.minTouchTarget,
                        minHeight = PharosSpacing.minTouchTarget
                    )
                ) {
                    Text(
                        text = stringResource(R.string.editor_save),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDatePicker = false },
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
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = {
                Text(
                    text = stringResource(R.string.editor_discard_title),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = { Text(stringResource(R.string.editor_discard_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardDialog = false
                        if (!isSubmitting) {
                            onCancel()
                        }
                    },
                    modifier = Modifier.defaultMinSize(
                        minWidth = PharosSpacing.minTouchTarget,
                        minHeight = PharosSpacing.minTouchTarget
                    )
                ) {
                    Text(
                        text = stringResource(R.string.editor_discard_confirm),
                        color = PharosTheme.colors.danger,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDiscardDialog = false },
                    modifier = Modifier.defaultMinSize(
                        minWidth = PharosSpacing.minTouchTarget,
                        minHeight = PharosSpacing.minTouchTarget
                    )
                ) {
                    Text(
                        text = stringResource(R.string.editor_keep_editing),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        )
    }
}

@Composable
private fun EditorValidationBanner(
    message: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = FieldShape,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditorPhotoHeader(
    displayName: String,
    photoPreview: ImageBitmap?,
    isFavorite: Boolean,
    hasPhoto: Boolean,
    isProcessing: Boolean,
    isSubmitting: Boolean,
    onPickPhoto: () -> Unit,
    onRemovePhoto: () -> Unit
) {
    val actionsEnabled = !isProcessing && !isSubmitting
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = PharosSpacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Box(
            modifier = Modifier
                .size(EditorAvatarSize)
                .clip(CircleShape)
                .clickable(
                    enabled = actionsEnabled,
                    role = Role.Button,
                    onClick = onPickPhoto
                ),
            contentAlignment = Alignment.Center
        ) {
            PharosAvatar(
                name = displayName,
                size = EditorAvatarSize,
                photo = photoPreview,
                isStarred = isFavorite
            )
            if (isProcessing) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(28.dp)
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .size(PhotoBadgeSize)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(2.dp)
                        .clip(CircleShape)
                        .background(PharosTheme.colors.accentSoft),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoCamera,
                        contentDescription = stringResource(R.string.editor_photo_change),
                        tint = PharosTheme.colors.accentInk,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            FilledTonalButton(
                onClick = onPickPhoto,
                enabled = actionsEnabled,
                modifier = Modifier.defaultMinSize(
                    minWidth = PharosSpacing.minTouchTarget,
                    minHeight = PharosSpacing.minTouchTarget
                )
            ) {
                Text(
                    text = stringResource(R.string.editor_photo_change),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (hasPhoto) {
                TextButton(
                    onClick = onRemovePhoto,
                    enabled = actionsEnabled,
                    modifier = Modifier.defaultMinSize(
                        minWidth = PharosSpacing.minTouchTarget,
                        minHeight = PharosSpacing.minTouchTarget
                    )
                ) {
                    Text(
                        text = stringResource(R.string.editor_photo_remove),
                        color = PharosTheme.colors.danger,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun PhoneEntryEditorRow(
    row: EditablePhoneRow,
    enabled: Boolean,
    isRussian: Boolean,
    onValueChange: (String) -> Unit,
    onTypeChange: (ContactFieldType) -> Unit,
    onTogglePrimary: () -> Unit,
    onRemove: () -> Unit
) {
    val formattedPreview = remember(row.number) {
        formatEditorPhonePreview(row.number)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            OutlinedTextField(
                value = row.number,
                onValueChange = onValueChange,
                enabled = enabled,
                label = {
                    Text(
                        text = stringResource(R.string.editor_phone_label),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                supportingText = if (formattedPreview != null) {
                    {
                        Text(
                            text = formatEditorPhoneHintLabel(formattedPreview, isRussian = isRussian),
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFeatureSettings = TABULAR_NUMBERS
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    null
                },
                singleLine = true,
                shape = FieldShape,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Phone,
                    imeAction = ImeAction.Next
                ),
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onTogglePrimary,
                enabled = enabled,
                modifier = Modifier
                    .padding(top = PharosSpacing.xs)
                    .size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = if (row.isPrimary) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                    contentDescription = stringResource(R.string.editor_primary_toggle),
                    tint = if (row.isPrimary) {
                        PharosTheme.colors.warning
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
            IconButton(
                onClick = onRemove,
                enabled = enabled,
                modifier = Modifier
                    .padding(top = PharosSpacing.xs)
                    .size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.editor_remove_field),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        FieldTypeSelector(
            selectedType = row.type,
            enabled = enabled,
            onTypeSelected = onTypeChange
        )
    }
}

@Composable
private fun EmailEntryEditorRow(
    row: EditableEmailRow,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
    onTypeChange: (ContactFieldType) -> Unit,
    onTogglePrimary: () -> Unit,
    onRemove: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            OutlinedTextField(
                value = row.address,
                onValueChange = onValueChange,
                enabled = enabled,
                label = {
                    Text(
                        text = stringResource(R.string.editor_email_label),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                singleLine = true,
                shape = FieldShape,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Next
                ),
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onTogglePrimary,
                enabled = enabled,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = if (row.isPrimary) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                    contentDescription = stringResource(R.string.editor_primary_toggle),
                    tint = if (row.isPrimary) {
                        PharosTheme.colors.warning
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
            IconButton(
                onClick = onRemove,
                enabled = enabled,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.editor_remove_field),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        FieldTypeSelector(
            selectedType = row.type,
            enabled = enabled,
            onTypeSelected = onTypeChange
        )
    }
}

@Composable
private fun AddressEntryEditorRow(
    row: EditableAddressRow,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
    onTypeChange: (ContactFieldType) -> Unit,
    onRemove: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            OutlinedTextField(
                value = row.formatted,
                onValueChange = onValueChange,
                enabled = enabled,
                label = {
                    Text(
                        text = stringResource(R.string.editor_address_label),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                maxLines = ADDRESS_MAX_LINES,
                shape = FieldShape,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words
                ),
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onRemove,
                enabled = enabled,
                modifier = Modifier
                    .padding(top = PharosSpacing.xxs)
                    .size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.editor_remove_field),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        FieldTypeSelector(
            selectedType = row.type,
            enabled = enabled,
            onTypeSelected = onTypeChange
        )
    }
}

@Composable
private fun WebsiteEntryEditorRow(
    row: EditableWebsiteRow,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
    onRemove: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
    ) {
        OutlinedTextField(
            value = row.url,
            onValueChange = onValueChange,
            enabled = enabled,
            label = {
                Text(
                    text = stringResource(R.string.editor_website_label),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            singleLine = true,
            shape = FieldShape,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Next
            ),
            modifier = Modifier.weight(1f)
        )
        IconButton(
            onClick = onRemove,
            enabled = enabled,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = stringResource(R.string.editor_remove_field),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun BirthdayEditorRow(
    birthday: String?,
    enabled: Boolean,
    onPickClick: () -> Unit,
    onClearClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .clickable(enabled = enabled, role = Role.Button, onClick = onPickClick)
            .padding(start = PharosSpacing.md, end = PharosSpacing.xxs, top = PharosSpacing.xs, bottom = PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.CalendarToday,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(PharosSpacing.sm))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.editor_birthday_label),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = birthday?.takeIf { it.isNotBlank() }
                    ?: stringResource(R.string.editor_birthday_pick),
                style = MaterialTheme.typography.bodyLarge,
                color = if (birthday.isNullOrBlank()) {
                    PharosTheme.colors.accentInk
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (!birthday.isNullOrBlank()) {
            IconButton(
                onClick = onClearClick,
                enabled = enabled,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.editor_birthday_clear),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun FieldTypeSelector(
    selectedType: ContactFieldType,
    enabled: Boolean,
    onTypeSelected: (ContactFieldType) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Box {
        TextButton(
            onClick = { expanded = true },
            enabled = enabled,
            modifier = Modifier.defaultMinSize(
                minWidth = PharosSpacing.minTouchTarget,
                minHeight = PharosSpacing.minTouchTarget
            )
        ) {
            Text(
                text = stringResource(fieldTypeLabelRes(selectedType)),
                style = MaterialTheme.typography.labelLarge,
                color = PharosTheme.colors.accentInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Icon(
                imageVector = Icons.Rounded.ArrowDropDown,
                contentDescription = null,
                tint = PharosTheme.colors.accentInk
            )
        }
        DropdownMenu(
            expanded = expanded && enabled,
            onDismissRequest = { expanded = false }
        ) {
            ContactFieldType.entries.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(fieldTypeLabelRes(option)),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    onClick = {
                        expanded = false
                        onTypeSelected(option)
                    },
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                )
            }
        }
    }
}

@Composable
private fun AddFieldRowButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(
                minWidth = PharosSpacing.minTouchTarget,
                minHeight = PharosSpacing.minTouchTarget
            )
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Icon(
            imageVector = Icons.Rounded.Add,
            contentDescription = null,
            tint = PharosTheme.colors.accentInk,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = PharosTheme.colors.accentInk,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun fieldTypeLabelRes(type: ContactFieldType): Int = when (type) {
    ContactFieldType.MOBILE -> R.string.field_type_mobile
    ContactFieldType.HOME -> R.string.field_type_home
    ContactFieldType.WORK -> R.string.field_type_work
    ContactFieldType.MAIN -> R.string.field_type_main
    ContactFieldType.OTHER -> R.string.field_type_other
}

private fun parseIsoDateToUtcMillis(value: String?): Long? {
    val trimmed = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return runCatching {
        LocalDate.parse(trimmed, DateTimeFormatter.ISO_LOCAL_DATE)
            .atStartOfDay(ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
    }.getOrNull()
}

private fun formatUtcMillisToIsoDate(utcMillis: Long): String =
    Instant.ofEpochMilli(utcMillis)
        .atZone(ZoneOffset.UTC)
        .toLocalDate()
        .format(DateTimeFormatter.ISO_LOCAL_DATE)

private data class EditablePhoneRow(
    val id: Long,
    val number: String,
    val type: ContactFieldType = ContactFieldType.MOBILE,
    val label: String? = null,
    val isPrimary: Boolean = false
)

private data class EditableEmailRow(
    val id: Long,
    val address: String,
    val type: ContactFieldType = ContactFieldType.HOME,
    val label: String? = null,
    val isPrimary: Boolean = false
)

private data class EditableAddressRow(
    val id: Long,
    val formatted: String,
    val type: ContactFieldType = ContactFieldType.HOME,
    val label: String? = null
)

private data class EditableWebsiteRow(
    val id: Long,
    val url: String
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupsEditorSection(
    selectedGroups: List<String>,
    availableGroups: List<String>,
    draftGroup: String,
    enabled: Boolean,
    isRussian: Boolean,
    onDraftGroupChange: (String) -> Unit,
    onAddGroup: (String) -> Unit,
    onRemoveGroup: (String) -> Unit
) {
    val suggestedGroups = remember(availableGroups, selectedGroups) {
        val selectedLower = selectedGroups.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
        availableGroups
            .map(String::trim)
            .filter { it.isNotEmpty() && it.lowercase(Locale.ROOT) !in selectedLower }
            .distinctBy { it.lowercase(Locale.ROOT) }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(PharosSpacing.md),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
    ) {
        if (selectedGroups.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
            ) {
                selectedGroups.forEach { group ->
                    FilterChip(
                        selected = true,
                        onClick = { onRemoveGroup(group) },
                        enabled = enabled,
                        label = {
                            Text(
                                text = group,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        trailingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = editorLocalized("Удалить группу", "Remove group", isRussian),
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        modifier = Modifier.defaultMinSize(
                            minWidth = PharosSpacing.minTouchTarget,
                            minHeight = PharosSpacing.minTouchTarget
                        )
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            OutlinedTextField(
                value = draftGroup,
                onValueChange = onDraftGroupChange,
                enabled = enabled,
                label = {
                    Text(
                        text = editorLocalized("Добавить группу или метку", "Add group or label", isRussian),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                singleLine = true,
                shape = FieldShape,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        if (enabled && draftGroup.trim().isNotEmpty()) {
                            onAddGroup(draftGroup)
                        }
                    }
                ),
                modifier = Modifier.weight(1f)
            )
            FilledTonalButton(
                onClick = { onAddGroup(draftGroup) },
                enabled = enabled && draftGroup.trim().isNotEmpty(),
                modifier = Modifier.defaultMinSize(
                    minWidth = PharosSpacing.minTouchTarget,
                    minHeight = PharosSpacing.minTouchTarget
                )
            ) {
                Text(
                    text = editorLocalized("Добавить", "Add", isRussian),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (suggestedGroups.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
            ) {
                suggestedGroups.forEach { suggestion ->
                    FilterChip(
                        selected = false,
                        onClick = { onAddGroup(suggestion) },
                        enabled = enabled,
                        label = {
                            Text(
                                text = suggestion,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        modifier = Modifier.defaultMinSize(
                            minWidth = PharosSpacing.minTouchTarget,
                            minHeight = PharosSpacing.minTouchTarget
                        )
                    )
                }
            }
        }
    }
}

private fun editorLocalized(
    ru: String,
    en: String,
    isRussian: Boolean = Locale.getDefault().language == "ru"
): String = if (isRussian) ru else en

private data class EditorSnapshot(
    val displayName: String,
    val organization: String,
    val jobTitle: String,
    val birthday: String?,
    val note: String,
    val favorite: Boolean,
    val phones: List<EditablePhoneRow>,
    val emails: List<EditableEmailRow>,
    val addresses: List<EditableAddressRow>,
    val websites: List<EditableWebsiteRow>,
    val groups: List<String>
) {
    companion object {
        fun fromContact(contact: ContactRecord?): EditorSnapshot {
            if (contact == null) {
                return EditorSnapshot(
                    displayName = "",
                    organization = "",
                    jobTitle = "",
                    birthday = null,
                    note = "",
                    favorite = false,
                    phones = emptyList(),
                    emails = emptyList(),
                    addresses = emptyList(),
                    websites = emptyList(),
                    groups = emptyList()
                )
            }
            var seq = INITIAL_ROW_ID
            val phones = contact.effectivePhones().map { entry ->
                EditablePhoneRow(
                    id = seq++,
                    number = entry.number,
                    type = entry.type,
                    label = entry.label,
                    isPrimary = entry.isPrimary
                )
            }
            val emails = contact.effectiveEmails().map { entry ->
                EditableEmailRow(
                    id = seq++,
                    address = entry.address,
                    type = entry.type,
                    label = entry.label,
                    isPrimary = entry.isPrimary
                )
            }
            val addresses = contact.addresses.map { entry ->
                EditableAddressRow(
                    id = seq++,
                    formatted = entry.formatted,
                    type = entry.type,
                    label = entry.label
                )
            }
            val websites = contact.websites.map { url ->
                EditableWebsiteRow(id = seq++, url = url)
            }
            val groups = contact.groups
                .map(String::trim)
                .filter(String::isNotEmpty)
                .distinctBy { it.lowercase(Locale.ROOT) }
                .sorted()
            return EditorSnapshot(
                displayName = contact.displayName,
                organization = contact.organization,
                jobTitle = contact.title,
                birthday = contact.birthday,
                note = contact.note,
                favorite = contact.favorite,
                phones = phones,
                emails = emails,
                addresses = addresses,
                websites = websites,
                groups = groups
            )
        }
    }
}

private val StringListSaver: Saver<List<String>, ArrayList<String>> = Saver(
    save = { ArrayList(it) },
    restore = { it.toList() }
)

private val PhoneRowsSaver: Saver<List<EditablePhoneRow>, String> = Saver(
    save = { rows ->
        JSONArray().apply {
            rows.forEach { row ->
                put(
                    JSONObject().apply {
                        put("id", row.id)
                        put("number", row.number)
                        put("type", row.type.name)
                        if (row.label != null) put("label", row.label)
                        put("isPrimary", row.isPrimary)
                    }
                )
            }
        }.toString()
    },
    restore = { encoded ->
        runCatching {
            val array = JSONArray(encoded)
            List(array.length()) { index ->
                val obj = array.getJSONObject(index)
                EditablePhoneRow(
                    id = obj.optLong("id", index + INITIAL_ROW_ID),
                    number = obj.optString("number", ""),
                    type = runCatching {
                        ContactFieldType.valueOf(obj.optString("type", ContactFieldType.MOBILE.name))
                    }.getOrDefault(ContactFieldType.MOBILE),
                    label = if (obj.has("label") && !obj.isNull("label")) obj.getString("label") else null,
                    isPrimary = obj.optBoolean("isPrimary", false)
                )
            }
        }.getOrDefault(emptyList())
    }
)

private val EmailRowsSaver: Saver<List<EditableEmailRow>, String> = Saver(
    save = { rows ->
        JSONArray().apply {
            rows.forEach { row ->
                put(
                    JSONObject().apply {
                        put("id", row.id)
                        put("address", row.address)
                        put("type", row.type.name)
                        if (row.label != null) put("label", row.label)
                        put("isPrimary", row.isPrimary)
                    }
                )
            }
        }.toString()
    },
    restore = { encoded ->
        runCatching {
            val array = JSONArray(encoded)
            List(array.length()) { index ->
                val obj = array.getJSONObject(index)
                EditableEmailRow(
                    id = obj.optLong("id", index + INITIAL_ROW_ID),
                    address = obj.optString("address", ""),
                    type = runCatching {
                        ContactFieldType.valueOf(obj.optString("type", ContactFieldType.HOME.name))
                    }.getOrDefault(ContactFieldType.HOME),
                    label = if (obj.has("label") && !obj.isNull("label")) obj.getString("label") else null,
                    isPrimary = obj.optBoolean("isPrimary", false)
                )
            }
        }.getOrDefault(emptyList())
    }
)

private val AddressRowsSaver: Saver<List<EditableAddressRow>, String> = Saver(
    save = { rows ->
        JSONArray().apply {
            rows.forEach { row ->
                put(
                    JSONObject().apply {
                        put("id", row.id)
                        put("formatted", row.formatted)
                        put("type", row.type.name)
                        if (row.label != null) put("label", row.label)
                    }
                )
            }
        }.toString()
    },
    restore = { encoded ->
        runCatching {
            val array = JSONArray(encoded)
            List(array.length()) { index ->
                val obj = array.getJSONObject(index)
                EditableAddressRow(
                    id = obj.optLong("id", index + INITIAL_ROW_ID),
                    formatted = obj.optString("formatted", ""),
                    type = runCatching {
                        ContactFieldType.valueOf(obj.optString("type", ContactFieldType.HOME.name))
                    }.getOrDefault(ContactFieldType.HOME),
                    label = if (obj.has("label") && !obj.isNull("label")) obj.getString("label") else null
                )
            }
        }.getOrDefault(emptyList())
    }
)

private val WebsiteRowsSaver: Saver<List<EditableWebsiteRow>, String> = Saver(
    save = { rows ->
        JSONArray().apply {
            rows.forEach { row ->
                put(
                    JSONObject().apply {
                        put("id", row.id)
                        put("url", row.url)
                    }
                )
            }
        }.toString()
    },
    restore = { encoded ->
        runCatching {
            val array = JSONArray(encoded)
            List(array.length()) { index ->
                val obj = array.getJSONObject(index)
                EditableWebsiteRow(
                    id = obj.optLong("id", index + INITIAL_ROW_ID),
                    url = obj.optString("url", "")
                )
            }
        }.getOrDefault(emptyList())
    }
)

private fun normalizeGroupSet(groups: List<String>): Set<String> =
    groups.map { it.trim().lowercase(Locale.ROOT) }.filter(String::isNotEmpty).toSet()

private data class ProcessedPhoto(
    val preview: ImageBitmap,
    val jpegBytes: ByteArray
)

private fun normalizePhoneRows(rows: List<EditablePhoneRow>): List<PhoneEntry> =
    rows.mapNotNull { row ->
        val number = row.number.trim()
        if (number.isEmpty()) null else PhoneEntry(number, row.type, row.label, row.isPrimary)
    }

private fun normalizePhoneEntries(entries: List<PhoneEntry>): List<PhoneEntry> =
    entries.mapNotNull { entry ->
        val number = entry.number.trim()
        if (number.isEmpty()) null else entry.copy(number = number)
    }

private fun normalizeEmailRows(rows: List<EditableEmailRow>): List<EmailEntry> =
    rows.mapNotNull { row ->
        val address = row.address.trim()
        if (address.isEmpty()) null else EmailEntry(address, row.type, row.label, row.isPrimary)
    }

private fun normalizeEmailEntries(entries: List<EmailEntry>): List<EmailEntry> =
    entries.mapNotNull { entry ->
        val address = entry.address.trim()
        if (address.isEmpty()) null else entry.copy(address = address)
    }

private fun normalizeAddressRows(rows: List<EditableAddressRow>): List<PostalAddressEntry> =
    rows.mapNotNull { row ->
        val formatted = row.formatted.trim()
        if (formatted.isEmpty()) null else PostalAddressEntry(formatted, row.type, row.label)
    }

private fun normalizeAddressEntries(entries: List<PostalAddressEntry>): List<PostalAddressEntry> =
    entries.mapNotNull { entry ->
        val formatted = entry.formatted.trim()
        if (formatted.isEmpty()) null else entry.copy(formatted = formatted)
    }

private fun normalizeWebsiteRows(rows: List<EditableWebsiteRow>): List<String> =
    rows.map { it.url.trim() }.filter { it.isNotEmpty() }

private fun normalizeWebsiteUrls(urls: List<String>): List<String> =
    urls.map(String::trim).filter(String::isNotEmpty)

private suspend fun loadPreviewBitmapFromUri(
    resolver: ContentResolver,
    uriString: String
): ImageBitmap? = withContext(Dispatchers.IO) {
    val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return@withContext null
    if (!isAllowedPhotoScheme(uri)) return@withContext null
    val bytes = readBoundedBytes(resolver, uri) ?: return@withContext null
    val bitmap = decodeDownscaledBitmap(bytes, MAX_PHOTO_DIMENSION_PX) ?: return@withContext null
    bitmap.asImageBitmap()
}

private suspend fun decodeAndCompressPhoto(
    resolver: ContentResolver,
    uri: Uri
): ProcessedPhoto? = withContext(Dispatchers.IO) {
    if (!isAllowedPhotoScheme(uri)) return@withContext null
    val rawBytes = readBoundedBytes(resolver, uri) ?: return@withContext null
    val orientation = readExifOrientation(rawBytes)
    val decoded = decodeDownscaledBitmap(rawBytes, MAX_PHOTO_DIMENSION_PX) ?: return@withContext null
    val oriented = applyExifOrientation(decoded, orientation)
    val scaled = downscaleIfNeeded(oriented, MAX_PHOTO_DIMENSION_PX)
    val jpegBytes = ByteArrayOutputStream().use { out ->
        if (!scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) {
            return@withContext null
        }
        out.toByteArray()
    }
    ProcessedPhoto(
        preview = scaled.asImageBitmap(),
        jpegBytes = jpegBytes
    )
}

private fun isAllowedPhotoScheme(uri: Uri): Boolean {
    val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
    return scheme == ContentResolver.SCHEME_CONTENT || scheme == ContentResolver.SCHEME_FILE
}

private fun readBoundedBytes(resolver: ContentResolver, uri: Uri): ByteArray? = runCatching {
    resolver.openInputStream(uri)?.use { stream ->
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read <= 0) break
            total += read
            if (total > MAX_PHOTO_RAW_BYTES) return null
            output.write(buffer, 0, read)
        }
        output.toByteArray().takeIf { it.isNotEmpty() }
    }
}.getOrNull()

private fun decodeDownscaledBitmap(bytes: ByteArray, maxDimension: Int): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sampleSize = 1
    while (
        bounds.outWidth / sampleSize > maxDimension * 2 ||
        bounds.outHeight / sampleSize > maxDimension * 2
    ) {
        sampleSize *= 2
    }

    val decodeOptions = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
    }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)
}.getOrNull()

private fun readExifOrientation(bytes: ByteArray): Int = runCatching {
    bytes.inputStream().use { stream ->
        ExifInterface(stream).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        )
    }
}.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.postRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.postRotate(270f)
            matrix.postScale(-1f, 1f)
        }
        else -> return bitmap
    }
    return runCatching {
        val transformed = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (transformed !== bitmap) {
            bitmap.recycle()
        }
        transformed
    }.getOrDefault(bitmap)
}

private fun downscaleIfNeeded(bitmap: Bitmap, maxDimension: Int): Bitmap {
    val largest = max(bitmap.width, bitmap.height)
    if (largest <= maxDimension) return bitmap
    val ratio = maxDimension.toFloat() / largest.toFloat()
    val targetWidth = (bitmap.width * ratio).toInt().coerceAtLeast(1)
    val targetHeight = (bitmap.height * ratio).toInt().coerceAtLeast(1)
    return runCatching {
        val scaled = Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
        if (scaled !== bitmap) {
            bitmap.recycle()
        }
        scaled
    }.getOrDefault(bitmap)
}
