package team.pharos.messages.receiver

import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.provider.Telephony
import java.util.concurrent.Executors
import kotlinx.coroutines.runBlocking
import team.pharos.common.runCatchingCancellable
import team.pharos.messages.core.OtpExtractor
import team.pharos.messages.core.SpamFilterEngine
import team.pharos.messages.core.SpamRule
import team.pharos.messages.core.SpamRuleAction
import team.pharos.messages.core.SpamRuleType
import team.pharos.messages.core.SpamVerdict
import team.pharos.messages.data.PharosMessagesDatabase
import team.pharos.messages.data.SmsRepository
import team.pharos.messages.data.SpamRuleEntity

/**
 * Default SMS role receiver for [Telephony.Sms.Intents.SMS_DELIVER_ACTION].
 *
 * Concatenates multipart PDUs per sender, persists messages into [Telephony.Sms.Inbox] when
 * holding the default SMS role, and posts privacy-first notifications with redacted lock-screen
 * output.
 */
class SmsDeliverReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        val safeContext = context ?: return
        val safeIntent = intent ?: return
        if (safeIntent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return

        val rawMessages = runCatching {
            Telephony.Sms.Intents.getMessagesFromIntent(safeIntent)
        }.getOrNull()
        if (rawMessages.isNullOrEmpty()) return

        val subscriptionId = SmsNotificationHelper.extractSubscriptionId(safeIntent)
        val aggregated = aggregateMessagesBySender(rawMessages, subscriptionId)
        if (aggregated.isEmpty()) return

        val appContext = safeContext.applicationContext ?: safeContext
        val pendingResult = runCatching { goAsync() }.getOrNull()

        if (pendingResult == null) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                // Never run blocking DB queries on the main thread when goAsync() is unavailable.
                executor.execute {
                    try {
                        handleIncomingMessages(appContext, aggregated)
                    } catch (_: RuntimeException) {
                        // Never crash incoming SMS broadcast.
                    }
                }
            } else {
                try {
                    handleIncomingMessages(appContext, aggregated)
                } catch (_: RuntimeException) {
                    // Never crash incoming SMS broadcast.
                }
            }
            return
        }

        executor.execute {
            try {
                handleIncomingMessages(appContext, aggregated)
            } catch (_: RuntimeException) {
                // Never crash incoming SMS broadcast.
            } finally {
                runCatching { pendingResult.finish() }
            }
        }
    }

    private fun aggregateMessagesBySender(
        rawMessages: Array<out android.telephony.SmsMessage?>,
        subscriptionId: Int
    ): List<IncomingSmsPayload> {
        val now = System.currentTimeMillis()
        val grouped = LinkedHashMap<String, MessageAccumulator>()

        for (rawSms in rawMessages) {
            val sms = rawSms ?: continue
            val sender = (sms.displayOriginatingAddress?.takeIf { it.isNotBlank() }
                ?: sms.originatingAddress)
                ?.trim()
                .orEmpty()
            val bodyPart = sms.displayMessageBody?.takeIf { it.isNotEmpty() }
                ?: sms.messageBody
                ?: ""
            if (sender.isEmpty() || bodyPart.isEmpty()) continue

            val canonicalKey = SmsRepository.canonicalAddressKey(sender).ifEmpty { sender }
            val timestamp = sms.timestampMillis.takeIf { it > 0L } ?: now
            val accumulator = grouped.getOrPut(canonicalKey) { MessageAccumulator(sender, timestamp) }
            if (accumulator.body.length < SmsNotificationHelper.MAX_MESSAGE_BODY_LENGTH) {
                val remaining = SmsNotificationHelper.MAX_MESSAGE_BODY_LENGTH - accumulator.body.length
                accumulator.body.append(bodyPart.take(remaining))
            }
            if (timestamp > accumulator.timestampMillis) {
                accumulator.timestampMillis = timestamp
            }
        }

        return grouped.values.mapNotNull { acc ->
            val combinedBody = acc.body.toString().trim()
            if (acc.displaySender.isBlank() || combinedBody.isEmpty()) {
                null
            } else {
                IncomingSmsPayload(
                    sender = acc.displaySender.take(SmsNotificationHelper.MAX_RECIPIENT_LENGTH),
                    body = combinedBody,
                    timestampMillis = acc.timestampMillis,
                    subscriptionId = subscriptionId
                )
            }
        }
    }

    private fun handleIncomingMessages(
        context: Context,
        messages: List<IncomingSmsPayload>
    ) {
        val isDefaultSms = SmsNotificationHelper.isDefaultSmsApp(context)
        val dao = PharosMessagesDatabase.getInstance(context).messagesDao()
        val repository = SmsRepository(context, dao)
        val domainRules = runBlocking {
            runCatchingCancellable { dao.getAllSpamRules() }
                .getOrDefault(emptyList())
                .mapNotNull { it.toDomainRule() }
        }

        for (message in messages) {
            val verdict = SpamFilterEngine.evaluate(
                sender = message.sender,
                body = message.body,
                rules = domainRules
            )
            if (verdict is SpamVerdict.Blocked) {
                val saved = runBlocking {
                    runCatchingCancellable {
                        repository.saveQuarantinedMessage(
                            sender = message.sender,
                            body = message.body,
                            receivedAtMillis = message.timestampMillis,
                            matchedRuleLabel = verdict.reason,
                            simSubscriptionId = message.subscriptionId
                        )
                    }.isSuccess
                }
                if (saved) {
                    notifySmsStorageChanged(context)
                } else {
                    runCatching { MessagesChangeBus.notifyChanged() }
                }
                continue
            }

            val insertedUri = if (isDefaultSms) {
                insertIntoInboxSafely(context, message)
            } else {
                null
            }
            if (insertedUri != null) {
                notifySmsStorageChanged(context)
            }
            val metadata = runBlocking {
                runCatchingCancellable {
                    dao.getThreadMetadata(SmsRepository.canonicalAddressKey(message.sender))
                }.getOrNull()
            }
            if (metadata?.isMuted == true) {
                if (insertedUri == null) {
                    runCatching { MessagesChangeBus.notifyChanged() }
                }
                continue
            }

            val messageId = insertedUri?.let {
                runCatching { ContentUris.parseId(it) }.getOrDefault(-1L)
            } ?: -1L
            val threadId = resolveThreadIdSafely(
                context = context,
                insertedUri = insertedUri,
                sender = message.sender,
                canCreateThread = isDefaultSms
            )
            val otpCode = OtpExtractor.extract(message.body)?.code
                ?: SmsNotificationHelper.extractOtpFallback(message.body)

            SmsNotificationHelper.showIncomingSmsNotification(
                context = context,
                sender = message.sender,
                body = message.body,
                messageId = messageId,
                threadId = threadId,
                subscriptionId = message.subscriptionId,
                redactOnLockScreen = true,
                otpCode = otpCode
            )
            if (insertedUri == null) {
                runCatching { MessagesChangeBus.notifyChanged() }
            }
        }
    }

    private fun notifySmsStorageChanged(context: Context) {
        runCatching { MessagesChangeBus.notifyChanged() }
        runCatching {
            context.contentResolver.notifyChange(Telephony.Sms.CONTENT_URI, null)
        }
    }

    private fun SpamRuleEntity.toDomainRule(): SpamRule? {
        val ruleType = runCatchingCancellable { SpamRuleType.valueOf(matchType) }.getOrNull()
            ?: return null
        val ruleAction = runCatchingCancellable { SpamRuleAction.valueOf(action) }.getOrNull()
            ?: return null
        return SpamRule(
            id = id,
            type = ruleType,
            pattern = pattern,
            action = ruleAction,
            note = label,
            createdAtMillis = createdAtMillis
        )
    }

    private fun insertIntoInboxSafely(
        context: Context,
        message: IncomingSmsPayload
    ): Uri? {
        val receivedAtMillis = System.currentTimeMillis()
        val values = ContentValues().apply {
            put(Telephony.Sms.ADDRESS, message.sender)
            put(Telephony.Sms.BODY, message.body)
            put(Telephony.Sms.DATE, receivedAtMillis)
            put(Telephony.Sms.DATE_SENT, message.timestampMillis)
            put(Telephony.Sms.READ, 0)
            put(Telephony.Sms.SEEN, 0)
            put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX)
            if (message.subscriptionId >= 0) {
                put(Telephony.Sms.SUBSCRIPTION_ID, message.subscriptionId)
            }
        }
        return try {
            context.contentResolver.insert(Telephony.Sms.Inbox.CONTENT_URI, values)
        } catch (_: SecurityException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    private fun resolveThreadIdSafely(
        context: Context,
        insertedUri: Uri?,
        sender: String,
        canCreateThread: Boolean
    ): Long {
        if (insertedUri != null) {
            val queried = try {
                context.contentResolver.query(
                    insertedUri,
                    arrayOf(Telephony.Sms.THREAD_ID),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getLong(0) else -1L
                } ?: -1L
            } catch (_: SecurityException) {
                -1L
            } catch (_: RuntimeException) {
                -1L
            }
            if (queried > 0L) return queried
        }

        if (!canCreateThread) return -1L
        return try {
            Telephony.Threads.getOrCreateThreadId(context, sender)
        } catch (_: SecurityException) {
            -1L
        } catch (_: RuntimeException) {
            -1L
        }
    }

    private data class IncomingSmsPayload(
        val sender: String,
        val body: String,
        val timestampMillis: Long,
        val subscriptionId: Int
    )

    private class MessageAccumulator(
        val displaySender: String,
        var timestampMillis: Long,
        val body: StringBuilder = StringBuilder()
    )

    companion object {
        private val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "pharos-sms-deliver").apply { isDaemon = true }
        }
    }
}
