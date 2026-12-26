package team.pharos.messages.receiver

import android.app.Service
import android.content.Intent
import android.net.Uri
import android.os.IBinder
import android.telephony.TelephonyManager
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Default SMS role service handling [TelephonyManager.ACTION_RESPOND_VIA_MESSAGE].
 *
 * Strictly validates the target URI scheme, recipient tokens, and message body before sending
 * via [android.telephony.SmsManager], and never logs message content or recipients.
 */
class HeadlessSmsSendService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action != TelephonyManager.ACTION_RESPOND_VIA_MESSAGE) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        val recipients = extractValidatedRecipients(intent.data)
        val messageBody = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
        if (recipients.isEmpty() ||
            messageBody.isEmpty() ||
            messageBody.length > SmsNotificationHelper.MAX_MESSAGE_BODY_LENGTH
        ) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        val subscriptionId = SmsNotificationHelper.extractSubscriptionId(intent)
        val appContext = applicationContext ?: this

        executor.execute {
            try {
                for (recipient in recipients) {
                    val sent = SmsNotificationHelper.sendTextSmsSafely(
                        context = appContext,
                        recipient = recipient,
                        body = messageBody,
                        subscriptionId = subscriptionId
                    )
                    if (sent) {
                        SmsNotificationHelper.insertSentMessageSafely(
                            context = appContext,
                            recipient = recipient,
                            body = messageBody,
                            subscriptionId = subscriptionId
                        )
                    }
                }
            } catch (_: RuntimeException) {
                // Never crash headless respond-via-message service.
            } finally {
                stopSelf(startId)
            }
        }

        return START_NOT_STICKY
    }

    private fun extractValidatedRecipients(uri: Uri?): List<String> {
        val safeUri = uri ?: return emptyList()
        val scheme = safeUri.scheme?.lowercase(Locale.ROOT) ?: return emptyList()
        if (scheme !in ALLOWED_SCHEMES) return emptyList()

        val rawPart = safeUri.schemeSpecificPart
            ?.substringBefore('?')
            ?.let(Uri::decode)
            ?.trim()
            .orEmpty()
        if (rawPart.isEmpty()) return emptyList()

        return rawPart.split(',')
            .map(SmsNotificationHelper::sanitizeRecipient)
            .filter(String::isNotEmpty)
            .distinct()
            .take(MAX_RECIPIENTS)
    }

    private companion object {
        val ALLOWED_SCHEMES = setOf("sms", "smsto", "mms", "mmsto")
        const val MAX_RECIPIENTS = 10

        val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "pharos-headless-sms").apply { isDaemon = true }
        }
    }
}
