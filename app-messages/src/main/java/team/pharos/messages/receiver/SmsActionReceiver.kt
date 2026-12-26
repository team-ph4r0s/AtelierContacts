package team.pharos.messages.receiver

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import android.telephony.SubscriptionManager
import android.widget.Toast
import androidx.core.app.RemoteInput
import java.util.concurrent.Executors

/**
 * Handles private notification actions (Copy OTP, Mark read, Quick Reply).
 *
 * Register in AndroidManifest.xml with `android:exported="false"`.
 */
class SmsActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        val safeContext = context ?: return
        val safeIntent = intent ?: return
        val action = safeIntent.action ?: return
        val appContext = safeContext.applicationContext ?: safeContext

        when (action) {
            ACTION_COPY_OTP -> handleCopyOtp(appContext, safeIntent)
            ACTION_MARK_READ -> handleMarkRead(appContext, safeIntent)
            ACTION_QUICK_REPLY -> handleQuickReply(appContext, safeIntent)
        }
    }

    private fun handleCopyOtp(context: Context, intent: Intent) {
        val otpCode = intent.getStringExtra(SmsNotificationHelper.EXTRA_OTP_CODE)
            ?.trim()
            ?.takeIf(SmsNotificationHelper::isValidOtpCode)
            ?: return

        val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
        val ru = SmsNotificationHelper.isRussian(context)
        val label = if (ru) "Код подтверждения" else "Verification code"
        val clip = ClipData.newPlainText(label, otpCode).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                description.extras = PersistableBundle().apply {
                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                }
            }
        }

        val copied = runCatching {
            clipboard.setPrimaryClip(clip)
            true
        }.getOrDefault(false)

        if (copied && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            val message = if (ru) "Код скопирован" else "Code copied"
            runCatching { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
        }
    }

    private fun handleMarkRead(context: Context, intent: Intent) {
        val notificationId = intent.getIntExtra(SmsNotificationHelper.EXTRA_NOTIFICATION_ID, -1)
        val messageId = intent.getLongExtra(SmsNotificationHelper.EXTRA_MESSAGE_ID, -1L)
        val threadId = intent.getLongExtra(SmsNotificationHelper.EXTRA_THREAD_ID, -1L)

        SmsNotificationHelper.cancelNotification(context, notificationId)

        val pendingResult = runCatching { goAsync() }.getOrNull()
        runAsync(pendingResult) {
            SmsNotificationHelper.markAsReadSafely(context, messageId, threadId)
        }
    }

    private fun handleQuickReply(context: Context, intent: Intent) {
        val replyText = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(SmsNotificationHelper.REMOTE_INPUT_KEY)
            ?.toString()
            ?.trim()
            .orEmpty()
        val recipient = SmsNotificationHelper.sanitizeRecipient(
            intent.getStringExtra(SmsNotificationHelper.EXTRA_SENDER).orEmpty()
        )
        if (recipient.isEmpty() ||
            replyText.isEmpty() ||
            replyText.length > SmsNotificationHelper.MAX_MESSAGE_BODY_LENGTH
        ) {
            return
        }

        val subscriptionId = intent.getIntExtra(
            SmsNotificationHelper.EXTRA_SUBSCRIPTION_ID,
            SubscriptionManager.INVALID_SUBSCRIPTION_ID
        )
        val messageId = intent.getLongExtra(SmsNotificationHelper.EXTRA_MESSAGE_ID, -1L)
        val threadId = intent.getLongExtra(SmsNotificationHelper.EXTRA_THREAD_ID, -1L)
        val notificationId = intent.getIntExtra(SmsNotificationHelper.EXTRA_NOTIFICATION_ID, -1)

        val pendingResult = runCatching { goAsync() }.getOrNull()
        runAsync(pendingResult) {
            val sent = SmsNotificationHelper.sendTextSmsSafely(
                context = context,
                recipient = recipient,
                body = replyText,
                subscriptionId = subscriptionId
            )
            if (sent) {
                SmsNotificationHelper.insertSentMessageSafely(
                    context = context,
                    recipient = recipient,
                    body = replyText,
                    subscriptionId = subscriptionId
                )
                SmsNotificationHelper.markAsReadSafely(context, messageId, threadId)
                SmsNotificationHelper.cancelNotification(context, notificationId)
            }
        }
    }

    private fun runAsync(pendingResult: PendingResult?, block: () -> Unit) {
        if (pendingResult == null) {
            try {
                block()
            } catch (_: RuntimeException) {
                // Never crash broadcast receiver.
            }
            return
        }
        executor.execute {
            try {
                block()
            } catch (_: RuntimeException) {
                // Never crash broadcast receiver.
            } finally {
                runCatching { pendingResult.finish() }
            }
        }
    }

    companion object {
        const val ACTION_COPY_OTP = "team.pharos.messages.action.COPY_OTP"
        const val ACTION_MARK_READ = "team.pharos.messages.action.MARK_READ"
        const val ACTION_QUICK_REPLY = "team.pharos.messages.action.QUICK_REPLY"

        private val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "pharos-sms-action").apply { isDaemon = true }
        }
    }
}
