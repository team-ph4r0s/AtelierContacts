package team.pharos.messages.receiver

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import java.util.Locale
import team.pharos.common.PhoneNormalizer
import team.pharos.messages.data.SmsRepository

/**
 * Privacy-first notification builder and shared SMS helpers for incoming messages.
 *
 * Lock-screen invariant: every message notification uses [NotificationCompat.VISIBILITY_PRIVATE]
 * and attaches a redacted [NotificationCompat.Builder.setPublicVersion] containing only generic
 * text so sender names, message bodies, and OTP codes are never exposed on the lock screen.
 */
object SmsNotificationHelper {

    const val CHANNEL_INCOMING = "pharos_messages_incoming"
    const val REMOTE_INPUT_KEY = "team.pharos.messages.remote_input.REPLY_TEXT"

    const val EXTRA_MESSAGE_ID = "team.pharos.messages.extra.MESSAGE_ID"
    const val EXTRA_THREAD_ID = "team.pharos.messages.extra.THREAD_ID"
    const val EXTRA_SENDER = "team.pharos.messages.extra.SENDER"
    const val EXTRA_SUBSCRIPTION_ID = "team.pharos.messages.extra.SUBSCRIPTION_ID"
    const val EXTRA_NOTIFICATION_ID = "team.pharos.messages.extra.NOTIFICATION_ID"
    const val EXTRA_OTP_CODE = "team.pharos.messages.extra.OTP_CODE"

    private const val MAIN_ACTIVITY_CLASS = "team.pharos.messages.MainActivity"
    private const val NOTIFICATION_ID_SMS_BASE = 410_000
    private const val NOTIFICATION_ID_MMS_BASE = 1_420_000
    private const val NOTIFICATION_ID_RANGE = 1_000_000

    private const val MAX_OTP_SCAN_LENGTH = 4_096
    private const val MIN_OTP_LENGTH = 4
    private const val MAX_OTP_LENGTH = 8
    internal const val MAX_RECIPIENT_LENGTH = 64
    internal const val MAX_MESSAGE_BODY_LENGTH = 2_000

    private val DISALLOWED_RECIPIENT_CHARS = setOf('/', '\\', '?', '&', ';', '<', '>', '\'', '"', '\u0000')

    private val OTP_LABEL_BEFORE_CODE = Regex(
        pattern = """(?iu)(?<![\p{L}\p{N}])(?:verification\s+code|security\s+code|login\s+code|one[-\s]?time\s+(?:code|pass(?:word|code))|auth(?:entication)?\s+code|confirm(?:ation)?\s+code|sms[-\s]?code|passcode|password|otp|pin|code|код(?:\s+(?:подтверждения|авторизации|входа|доступа|безопасности|проверки))?|смс[-\s]?код|одноразов\p{L}*\s+(?:код|пароль)|проверочн\p{L}*\s+код|секретн\p{L}*\s+код|пароль(?:\s+для\s+входа)?|пин)(?![\p{L}\p{N}])(?:\s+(?:is|для\s+входа|входа|подтверждения))?\s*[:=\-–—]?\s*(?<![*•+\d$€£₽¥])(\d{3}[\s-]\d{3}|\d{4}[\s-]\d{4}|\d{4,8})(?![\d.,%$€£₽¥]|\s*(?:руб|rub|usd|eur|₽|\$|€|£))""",
    )

    private val CODE_BEFORE_OTP_LABEL = Regex(
        pattern = """(?iu)(?<![*•+\d$€£₽¥])(\d{4,8})(?![\d.,%$€£₽¥]|\s*(?:руб|rub|usd|eur|₽|\$|€|£))\s*(?:[-–—:]\s*|\s+)(?:is\s+(?:your\s+)?(?:verification\s+|security\s+|login\s+|one[-\s]?time\s+)?(?:code|otp|passcode|pin|password)|(?:это\s+)?ваш\s+(?:одноразов\p{L}*\s+|проверочн\p{L}*\s+|секретн\p{L}*\s+)?(?:код|пароль|пин))(?![\p{L}\p{N}])""",
    )

    private val STRONG_OTP_KEYWORD = Regex(
        pattern = """(?iu)(?<![\p{L}\p{N}])(?:otp|passcode|verification\s+code|one[-\s]?time|2fa|код\s+подтверждения|никому\s+не\s+сообщ\p{L}*|не\s+передавайте)(?![\p{L}\p{N}])""",
    )

    private val STANDALONE_DIGITS = Regex(
        pattern = """(?<![*•+\d$€£₽¥:/.-])(\d{4,8})(?![\d.,%$€£₽¥:/.-]|\s*(?:руб|rub|usd|eur|₽|\$|€|£|г\.|года|год))""",
    )

    private val YEAR_REGEX = Regex("""^(?:19|20)\d{2}$""")

    fun ensureChannel(context: Context) {
        val appContext = context.applicationContext ?: context
        val ru = isRussian(appContext)
        val channelName = if (ru) "Входящие сообщения" else "Incoming messages"
        val channelDescription = if (ru) {
            "Уведомления о новых SMS и MMS. Содержимое скрыто на экране блокировки."
        } else {
            "Notifications for new SMS and MMS. Content is redacted on the lock screen."
        }
        runCatching {
            val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_INCOMING,
                channelName,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = channelDescription
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                enableVibration(true)
                setShowBadge(true)
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Posts a privacy-first incoming SMS notification.
     *
     * Note: [redactOnLockScreen] is retained for signature compatibility; lock-screen rendering
     * is unconditionally kept [NotificationCompat.VISIBILITY_PRIVATE] with a redacted public
     * version so sender text, bodies, and OTP codes never appear on the lock screen.
     */
    fun showIncomingSmsNotification(
        context: Context,
        sender: String,
        body: String,
        messageId: Long,
        threadId: Long,
        subscriptionId: Int,
        redactOnLockScreen: Boolean = true,
        otpCode: String? = null
    ) {
        val appContext = context.applicationContext ?: context
        ensureChannel(appContext)
        if (!canPostNotifications(appContext)) return

        val safeSender = sanitizeRecipient(sender)
        val safeBody = body.trim().take(MAX_MESSAGE_BODY_LENGTH)
        val validOtp = otpCode?.trim()?.takeIf(::isValidOtpCode)
        val notificationId = notificationIdForSms(threadId, messageId, safeSender)
        val ru = isRussian(appContext)

        val contactDisplayName = resolveContactDisplayNameSafely(appContext, safeSender)
        val title = resolveNotificationTitle(
            sender = safeSender,
            contactDisplayName = contactDisplayName,
            isRussian = ru
        )
        val contentIntent = buildContentPendingIntent(
            context = appContext,
            sender = safeSender,
            threadId = threadId,
            messageId = messageId,
            subscriptionId = subscriptionId,
            requestCode = notificationId * 4
        )

        val builder = NotificationCompat.Builder(appContext, CHANNEL_INCOMING)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(title)
            .setContentText(safeBody)
            .setStyle(NotificationCompat.BigTextStyle().bigText(safeBody))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(buildPublicRedactedNotification(appContext))
            .setContentIntent(contentIntent)

        // Lock-screen privacy invariant: always VISIBILITY_PRIVATE with redacted publicVersion,
        // even when redactOnLockScreen is false (parameter retained for API compatibility).
        if (redactOnLockScreen || validOtp != null) {
            builder.setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        }

        if (validOtp != null) {
            val copyLabel = if (ru) "Копировать код" else "Copy code"
            val copyIntent = buildCopyOtpPendingIntent(
                context = appContext,
                otpCode = validOtp,
                notificationId = notificationId,
                messageId = messageId,
                threadId = threadId,
                requestCode = notificationId * 4 + 1
            )
            builder.addAction(0, copyLabel, copyIntent)
        }

        val replyAction = buildQuickReplyAction(
            context = appContext,
            ru = ru,
            sender = safeSender,
            subscriptionId = subscriptionId,
            messageId = messageId,
            threadId = threadId,
            notificationId = notificationId,
            requestCode = notificationId * 4 + 2
        )
        builder.addAction(replyAction)

        val markReadLabel = if (ru) "Прочитано" else "Mark read"
        val markReadIntent = buildMarkReadPendingIntent(
            context = appContext,
            messageId = messageId,
            threadId = threadId,
            notificationId = notificationId,
            requestCode = notificationId * 4 + 3
        )
        builder.addAction(0, markReadLabel, markReadIntent)

        postSafely(appContext, notificationId, builder.build())
    }

    /**
     * Posts a generic privacy-first MMS arrival notification without fetching network content.
     */
    fun showIncomingMmsNotification(
        context: Context,
        threadId: Long = -1L,
        subscriptionId: Int = SubscriptionManager.INVALID_SUBSCRIPTION_ID
    ) {
        val appContext = context.applicationContext ?: context
        ensureChannel(appContext)
        if (!canPostNotifications(appContext)) return

        val ru = isRussian(appContext)
        val notificationId = if (threadId > 0L) {
            NOTIFICATION_ID_MMS_BASE + ((threadId.hashCode() and 0x7FFF_FFFF) % NOTIFICATION_ID_RANGE)
        } else {
            NOTIFICATION_ID_MMS_BASE
        }
        val title = if (ru) "Сообщения" else "Messages"
        val bodyText = if (ru) "Получено MMS-сообщение" else "MMS message received"

        val contentIntent = buildContentPendingIntent(
            context = appContext,
            sender = "",
            threadId = threadId,
            messageId = -1L,
            subscriptionId = subscriptionId,
            requestCode = notificationId
        )

        val notification = NotificationCompat.Builder(appContext, CHANNEL_INCOMING)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(title)
            .setContentText(bodyText)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(buildPublicRedactedNotification(appContext))
            .setContentIntent(contentIntent)
            .build()

        postSafely(appContext, notificationId, notification)
    }

    fun cancelNotification(context: Context, notificationId: Int) {
        if (notificationId <= 0) return
        val appContext = context.applicationContext ?: context
        runCatching {
            NotificationManagerCompat.from(appContext).cancel(notificationId)
        }
    }

    /**
     * Self-contained 4–8 digit EN/RU OTP extractor aligned with the `OtpExtractor` contract.
     */
    fun extractOtpFallback(body: String): String? {
        if (body.isBlank() || body.length > MAX_OTP_SCAN_LENGTH) return null

        val directMatch = OTP_LABEL_BEFORE_CODE.find(body)?.groupValues?.getOrNull(1)
        if (directMatch != null) {
            val normalized = directMatch.filter(Char::isDigit)
            if (isValidOtpCode(normalized)) return normalized
        }

        val reverseMatch = CODE_BEFORE_OTP_LABEL.find(body)?.groupValues?.getOrNull(1)
        if (reverseMatch != null && isValidOtpCode(reverseMatch)) {
            return reverseMatch
        }

        if (!STRONG_OTP_KEYWORD.containsMatchIn(body)) return null

        val candidates = STANDALONE_DIGITS.findAll(body)
            .map { it.groupValues[1] }
            .filter { token -> isValidOtpCode(token) && !YEAR_REGEX.matches(token) }
            .toList()

        return candidates.firstOrNull { it.length == 6 } ?: candidates.firstOrNull()
    }

    internal fun isValidOtpCode(candidate: String): Boolean =
        candidate.length in MIN_OTP_LENGTH..MAX_OTP_LENGTH && candidate.all(Char::isDigit)

    internal fun isRussian(context: Context): Boolean {
        val locales = context.resources.configuration.locales
        val locale = if (locales.isEmpty) Locale.getDefault() else locales[0]
        return locale?.language?.lowercase(Locale.ROOT) == "ru"
    }

    internal fun isDefaultSmsApp(context: Context): Boolean =
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val roleManager = context.getSystemService(RoleManager::class.java)
                roleManager?.isRoleHeld(RoleManager.ROLE_SMS) == true
            } else {
                Telephony.Sms.getDefaultSmsPackage(context) == context.packageName
            }
        }.getOrDefault(false)

    internal fun resolveNotificationTitle(
        sender: String,
        contactDisplayName: String?,
        isRussian: Boolean
    ): String {
        val cleanContactName = contactDisplayName
            ?.let(SmsRepository::sanitizeMmsDisplayText)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        if (cleanContactName != null) return cleanContactName

        val formattedSender = formatSenderForNotification(sender)
        if (formattedSender.isNotEmpty()) return formattedSender
        return if (isRussian) "Сообщение" else "Message"
    }

    internal fun formatSenderForNotification(rawSender: String): String {
        val safeSender = sanitizeRecipient(rawSender)
        if (safeSender.isEmpty()) return ""
        if (SmsRepository.isMultiRecipientAddress(safeSender)) {
            return SmsRepository.formatDisplayAddress(safeSender).trim().ifEmpty { safeSender }
        }
        return PhoneNormalizer.format(safeSender).trim().ifEmpty { safeSender }
    }

    private fun resolveContactDisplayNameSafely(context: Context, address: String): String? {
        if (address.isEmpty() || !address.any(Char::isDigit)) return null
        val hasContactsPermission = runCatching {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CONTACTS
            ) == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (!hasContactsPermission) return null

        queryContactDisplayName(context, address)?.let { return it }
        val canonical = PhoneNormalizer.normalize(address)
        if (canonical != null && canonical != address) {
            return queryContactDisplayName(context, canonical)
        }
        return null
    }

    private fun queryContactDisplayName(context: Context, queryNumber: String): String? =
        try {
            val lookupUri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(queryNumber)
            )
            context.contentResolver.query(
                lookupUri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.PhoneLookup.DISPLAY_NAME)
                if (nameIdx >= 0 && cursor.moveToFirst() && !cursor.isNull(nameIdx)) {
                    cursor.getString(nameIdx)
                        ?.let(SmsRepository::sanitizeMmsDisplayText)
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                } else {
                    null
                }
            }
        } catch (_: SecurityException) {
            null
        } catch (_: RuntimeException) {
            null
        }

    internal fun sanitizeRecipient(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_RECIPIENT_LENGTH) return ""
        val cleaned = buildString(trimmed.length) {
            for (ch in trimmed) {
                if (isUnsafeRecipientChar(ch)) continue
                append(ch)
            }
        }.trim()
        return if (cleaned.any(Char::isLetterOrDigit)) cleaned else ""
    }

    private fun isUnsafeRecipientChar(ch: Char): Boolean =
        ch < ' ' ||
            ch == '\u007F' ||
            ch in '\u0080'..'\u009F' ||
            ch in '\u200B'..'\u200F' ||
            ch == '\u061C' ||
            ch in '\u202A'..'\u202E' ||
            ch in '\u2066'..'\u2069' ||
            ch == '\uFEFF' ||
            ch in DISALLOWED_RECIPIENT_CHARS

    internal fun extractSubscriptionId(intent: Intent): Int {
        val direct = intent.getIntExtra("subscription", SubscriptionManager.INVALID_SUBSCRIPTION_ID)
        if (direct != SubscriptionManager.INVALID_SUBSCRIPTION_ID && direct >= 0) return direct

        val extraIndex = intent.getIntExtra(
            SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX,
            SubscriptionManager.INVALID_SUBSCRIPTION_ID
        )
        if (extraIndex != SubscriptionManager.INVALID_SUBSCRIPTION_ID && extraIndex >= 0) return extraIndex

        val subId = intent.getIntExtra("subId", SubscriptionManager.INVALID_SUBSCRIPTION_ID)
        if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && subId >= 0) return subId

        return SubscriptionManager.INVALID_SUBSCRIPTION_ID
    }

    internal fun sendTextSmsSafely(
        context: Context,
        recipient: String,
        body: String,
        subscriptionId: Int
    ): Boolean {
        val safeRecipient = sanitizeRecipient(recipient)
        val safeBody = body.trim()
        if (safeRecipient.isEmpty() || safeBody.isEmpty() || safeBody.length > MAX_MESSAGE_BODY_LENGTH) {
            return false
        }
        val hasSendPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasSendPermission) return false

        val smsManager = resolveSmsManager(context, subscriptionId) ?: return false
        return try {
            val parts = smsManager.divideMessage(safeBody)
            if (parts.size > 1) {
                smsManager.sendMultipartTextMessage(safeRecipient, null, parts, null, null)
            } else {
                smsManager.sendTextMessage(safeRecipient, null, safeBody, null, null)
            }
            true
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        } catch (_: RuntimeException) {
            false
        }
    }

    internal fun insertSentMessageSafely(
        context: Context,
        recipient: String,
        body: String,
        subscriptionId: Int
    ): Long {
        if (!isDefaultSmsApp(context)) return -1L
        val values = ContentValues().apply {
            put(Telephony.Sms.ADDRESS, recipient)
            put(Telephony.Sms.BODY, body)
            put(Telephony.Sms.DATE, System.currentTimeMillis())
            put(Telephony.Sms.READ, 1)
            put(Telephony.Sms.SEEN, 1)
            put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_SENT)
            if (subscriptionId >= 0) {
                put(Telephony.Sms.SUBSCRIPTION_ID, subscriptionId)
            }
        }
        return try {
            val uri = context.contentResolver.insert(Telephony.Sms.Sent.CONTENT_URI, values)
            uri?.let { runCatching { ContentUris.parseId(it) }.getOrDefault(-1L) } ?: -1L
        } catch (_: SecurityException) {
            -1L
        } catch (_: RuntimeException) {
            -1L
        }
    }

    internal fun markAsReadSafely(
        context: Context,
        messageId: Long,
        threadId: Long
    ) {
        if (!isDefaultSmsApp(context)) return
        val values = ContentValues().apply {
            put(Telephony.Sms.READ, 1)
            put(Telephony.Sms.SEEN, 1)
        }
        val (selection, args) = when {
            messageId > 0L -> "${Telephony.Sms._ID} = ?" to arrayOf(messageId.toString())
            threadId > 0L -> "${Telephony.Sms.THREAD_ID} = ? AND ${Telephony.Sms.READ} = 0" to arrayOf(threadId.toString())
            else -> return
        }
        try {
            context.contentResolver.update(Telephony.Sms.CONTENT_URI, values, selection, args)
        } catch (_: SecurityException) {
            // Default SMS role may have been revoked between check and update.
        } catch (_: RuntimeException) {
            // Ignore provider failures safely.
        }
    }

    private fun resolveSmsManager(context: Context, subscriptionId: Int): SmsManager? {
        val hasValidSub = subscriptionId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && subscriptionId >= 0
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val base = context.getSystemService(SmsManager::class.java) ?: return null
                if (hasValidSub) base.createForSubscriptionId(subscriptionId) else base
            } else {
                @Suppress("DEPRECATION")
                if (hasValidSub) {
                    SmsManager.getSmsManagerForSubscriptionId(subscriptionId)
                } else {
                    SmsManager.getDefault()
                }
            }
        }.getOrNull()
    }

    private fun buildPublicRedactedNotification(context: Context): Notification {
        val ru = isRussian(context)
        val appTitle = if (ru) "Сообщения" else "Messages"
        val redactedText = if (ru) "Новое сообщение" else "New message"
        return NotificationCompat.Builder(context, CHANNEL_INCOMING)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(appTitle)
            .setContentText(redactedText)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
    }

    private fun buildContentPendingIntent(
        context: Context,
        sender: String,
        threadId: Long,
        messageId: Long,
        subscriptionId: Int,
        requestCode: Int
    ): PendingIntent {
        val dataUri = if (sender.isNotEmpty()) {
            Uri.fromParts("sms", sender, null)
        } else {
            Uri.parse("sms:")
        }
        val intent = Intent(Intent.ACTION_VIEW, dataUri).apply {
            component = ComponentName(context.packageName, MAIN_ACTIVITY_CLASS)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_THREAD_ID, threadId)
            putExtra(EXTRA_MESSAGE_ID, messageId)
            if (sender.isNotEmpty()) putExtra(EXTRA_SENDER, sender)
            if (subscriptionId >= 0) putExtra(EXTRA_SUBSCRIPTION_ID, subscriptionId)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildCopyOtpPendingIntent(
        context: Context,
        otpCode: String,
        notificationId: Int,
        messageId: Long,
        threadId: Long,
        requestCode: Int
    ): PendingIntent {
        val intent = Intent(context, SmsActionReceiver::class.java).apply {
            action = SmsActionReceiver.ACTION_COPY_OTP
            data = Uri.parse("pharos-msg://notify/otp/$notificationId/$threadId/$messageId")
            putExtra(EXTRA_OTP_CODE, otpCode)
            putExtra(EXTRA_NOTIFICATION_ID, notificationId)
            putExtra(EXTRA_MESSAGE_ID, messageId)
            putExtra(EXTRA_THREAD_ID, threadId)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildQuickReplyAction(
        context: Context,
        ru: Boolean,
        sender: String,
        subscriptionId: Int,
        messageId: Long,
        threadId: Long,
        notificationId: Int,
        requestCode: Int
    ): NotificationCompat.Action {
        val replyLabel = if (ru) "Ответить" else "Reply"
        val remoteInput = RemoteInput.Builder(REMOTE_INPUT_KEY)
            .setLabel(replyLabel)
            .build()

        val intent = Intent(context, SmsActionReceiver::class.java).apply {
            action = SmsActionReceiver.ACTION_QUICK_REPLY
            data = Uri.parse("pharos-msg://notify/reply/$notificationId/$threadId/$messageId")
            if (sender.isNotEmpty()) putExtra(EXTRA_SENDER, sender)
            putExtra(EXTRA_SUBSCRIPTION_ID, subscriptionId)
            putExtra(EXTRA_MESSAGE_ID, messageId)
            putExtra(EXTRA_THREAD_ID, threadId)
            putExtra(EXTRA_NOTIFICATION_ID, notificationId)
        }

        // Android 12+ requires FLAG_MUTABLE for RemoteInput PendingIntents; explicit class satisfies API 34+.
        val mutableFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_MUTABLE
        } else {
            0
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or mutableFlag
        )

        return NotificationCompat.Action.Builder(0, replyLabel, pendingIntent)
            .addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(false)
            .build()
    }

    private fun buildMarkReadPendingIntent(
        context: Context,
        messageId: Long,
        threadId: Long,
        notificationId: Int,
        requestCode: Int
    ): PendingIntent {
        val intent = Intent(context, SmsActionReceiver::class.java).apply {
            action = SmsActionReceiver.ACTION_MARK_READ
            data = Uri.parse("pharos-msg://notify/read/$notificationId/$threadId/$messageId")
            putExtra(EXTRA_MESSAGE_ID, messageId)
            putExtra(EXTRA_THREAD_ID, threadId)
            putExtra(EXTRA_NOTIFICATION_ID, notificationId)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun notificationIdForSms(threadId: Long, messageId: Long, sender: String): Int {
        val rawHash = when {
            threadId > 0L -> threadId.hashCode()
            messageId > 0L -> messageId.hashCode()
            else -> sender.hashCode()
        }
        return NOTIFICATION_ID_SMS_BASE + ((rawHash and 0x7FFF_FFFF) % NOTIFICATION_ID_RANGE)
    }

    @SuppressLint("MissingPermission")
    private fun postSafely(context: Context, notificationId: Int, notification: Notification) {
        if (!canPostNotifications(context)) return
        try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        } catch (_: SecurityException) {
            // Permission revoked between check and notify call.
        } catch (_: RuntimeException) {
            // Ignore platform notification dispatch failures.
        }
    }
}
