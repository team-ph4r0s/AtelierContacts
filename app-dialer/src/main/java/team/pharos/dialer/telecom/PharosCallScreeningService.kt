package team.pharos.dialer.telecom

import android.content.Context
import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telecom.TelecomManager
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import team.pharos.dialer.data.BlocklistRuleEntity
import team.pharos.dialer.data.PharosDialerDatabase

class PharosCallScreeningService : CallScreeningService() {

    private val screeningScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onScreenCall(callDetails: Call.Details) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            callDetails.callDirection != Call.Details.DIRECTION_INCOMING
        ) {
            respondToCall(callDetails, buildAllowResponse())
            return
        }

        val incomingNumber = extractIncomingNumber(callDetails)
        screeningScope.launch {
            val decision = evaluateSafely(incomingNumber)
            val response = if (decision.blocked) buildBlockResponse() else buildAllowResponse()
            runCatching { respondToCall(callDetails, response) }
        }
    }

    override fun onDestroy() {
        screeningScope.cancel()
        super.onDestroy()
    }

    private suspend fun evaluateSafely(incomingNumber: String?): BlockDecision {
        if (isEmergencyNumber(incomingNumber)) {
            return BlockDecision(blocked = false, reason = "emergency")
        }
        return try {
            withTimeoutOrNull(SCREENING_TIMEOUT_MS) {
                val prefs = applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val blockHiddenNumbers = prefs.getBoolean(KEY_BLOCK_HIDDEN_NUMBERS, false)
                val entities = PharosDialerDatabase.getInstance(applicationContext)
                    .dialerDao()
                    .getAllBlocklistRules()
                val rules = entities.mapNotNull(::toBlockRule)
                BlocklistMatcher.evaluate(
                    incomingNumber = incomingNumber,
                    rules = rules,
                    blockHiddenNumbers = blockHiddenNumbers
                )
            } ?: BlockDecision(blocked = false)
        } catch (_: Exception) {
            BlockDecision(blocked = false)
        }
    }

    private fun isEmergencyNumber(incomingNumber: String?): Boolean {
        val trimmed = incomingNumber?.trim().orEmpty()
        if (trimmed.isEmpty()) return false
        if (BlocklistMatcher.isEmergencyNumber(trimmed)) return true
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val telephonyManager = getSystemService(TelephonyManager::class.java)
                telephonyManager?.isEmergencyNumber(trimmed) == true
            } else {
                @Suppress("DEPRECATION")
                PhoneNumberUtils.isEmergencyNumber(trimmed)
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun extractIncomingNumber(callDetails: Call.Details): String? {
        return when (callDetails.handlePresentation) {
            TelecomManager.PRESENTATION_RESTRICTED,
            TelecomManager.PRESENTATION_UNKNOWN -> null
            else -> callDetails.handle?.schemeSpecificPart
        }
    }

    private fun toBlockRule(entity: BlocklistRuleEntity): BlockRule? {
        val matchType = BlockMatchType.entries.firstOrNull {
            it.name.equals(entity.matchType, ignoreCase = true)
        } ?: return null
        return BlockRule(
            id = entity.id,
            pattern = entity.pattern,
            matchType = matchType,
            label = entity.label,
            isAllowlist = entity.isAllowlist
        )
    }

    private fun buildBlockResponse(): CallResponse =
        CallResponse.Builder()
            .setDisallowCall(true)
            .setRejectCall(true)
            .setSkipCallLog(false)
            .setSkipNotification(true)
            .build()

    private fun buildAllowResponse(): CallResponse =
        CallResponse.Builder()
            .setDisallowCall(false)
            .setRejectCall(false)
            .setSkipCallLog(false)
            .setSkipNotification(false)
            .build()

    companion object {
        const val PREFS_NAME = "pharos_dialer_prefs"
        const val KEY_BLOCK_HIDDEN_NUMBERS = "blockHiddenNumbers"
        private const val SCREENING_TIMEOUT_MS = 1_500L
    }
}
