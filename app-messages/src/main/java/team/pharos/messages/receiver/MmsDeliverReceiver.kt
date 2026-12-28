package team.pharos.messages.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import java.util.Locale

/**
 * Default SMS role receiver for [Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION].
 *
 * Satisfies `ROLE_SMS` manifest requirements and posts a calm generic private notification
 * without performing any network access or parsing untrusted MMS payloads.
 */
class MmsDeliverReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        val safeContext = context ?: return
        val safeIntent = intent ?: return
        if (safeIntent.action != Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION) return

        val mimeType = safeIntent.type?.lowercase(Locale.ROOT)
        if (mimeType != null && mimeType != MMS_MIME_TYPE) return

        val appContext = safeContext.applicationContext ?: safeContext
        val subscriptionId = SmsNotificationHelper.extractSubscriptionId(safeIntent)

        try {
            SmsNotificationHelper.showIncomingMmsNotification(
                context = appContext,
                threadId = -1L,
                subscriptionId = subscriptionId
            )
        } catch (_: RuntimeException) {
            // Never crash WAP push deliver broadcast.
        } finally {
            runCatching { MessagesChangeBus.notifyChanged() }
        }
    }

    private companion object {
        const val MMS_MIME_TYPE = "application/vnd.wap.mms-message"
    }
}
