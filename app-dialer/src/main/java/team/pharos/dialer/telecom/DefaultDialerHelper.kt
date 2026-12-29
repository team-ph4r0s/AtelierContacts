package team.pharos.dialer.telecom

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat
import team.pharos.common.PhoneNormalizer

data class SimAccountInfo(
    val id: String,
    val label: String,
    val subInfoIndex: Int,
    val handle: PhoneAccountHandle?
)

object DefaultDialerHelper {

    private val DIALABLE_EXTRA_CHARS = setOf('+', '*', '#', ',', ';', 'p', 'w', 'P', 'W')

    fun isDefaultDialer(context: Context): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val roleManager = context.getSystemService(RoleManager::class.java)
                roleManager?.isRoleHeld(RoleManager.ROLE_DIALER) == true
            } else {
                val telecomManager = context.getSystemService(TelecomManager::class.java)
                telecomManager?.defaultDialerPackage == context.packageName
            }
        }.getOrDefault(false)
    }

    fun createDefaultDialerIntent(context: Context): Intent? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val roleManager = context.getSystemService(RoleManager::class.java)
                    ?: return@runCatching null
                if (!roleManager.isRoleAvailable(RoleManager.ROLE_DIALER)) {
                    return@runCatching null
                }
                roleManager.createRequestRoleIntent(RoleManager.ROLE_DIALER)
            } else {
                Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER).apply {
                    putExtra(
                        TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME,
                        context.packageName
                    )
                }
            }
        }.getOrNull()
    }

    @SuppressLint("MissingPermission")
    fun listSimAccounts(context: Context): List<SimAccountInfo> {
        val hasPhoneState = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPhoneState && !isDefaultDialer(context)) {
            return emptyList()
        }
        val telecomManager = context.getSystemService(TelecomManager::class.java)
            ?: return emptyList()
        val handles = try {
            telecomManager.callCapablePhoneAccounts
        } catch (_: SecurityException) {
            return emptyList()
        } catch (_: Exception) {
            return emptyList()
        }

        return handles.mapIndexed { index, handle ->
            val account = runCatching { telecomManager.getPhoneAccount(handle) }.getOrNull()
            val label = account?.label?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                ?: account?.shortDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                ?: handle.componentName.shortClassName.substringAfterLast('.').takeIf { it.isNotEmpty() }
                ?: "SIM ${index + 1}"
            val id = handle.id.takeIf { it.isNotBlank() } ?: "sim_$index"
            SimAccountInfo(
                id = id,
                label = label,
                subInfoIndex = index,
                handle = handle
            )
        }
    }

    fun placeCall(
        context: Context,
        rawNumber: String,
        phoneAccountHandle: PhoneAccountHandle? = null
    ): Boolean {
        val sanitized = sanitizeDialNumber(rawNumber)
        if (sanitized.isEmpty()) return false
        val telUri = Uri.fromParts("tel", sanitized, null)

        val hasCallPhonePermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED

        if (hasCallPhonePermission) {
            if (tryTelecomPlaceCall(context, telUri, phoneAccountHandle)) return true
            if (tryActionCall(context, telUri, phoneAccountHandle)) return true
        }

        return tryActionDial(context, telUri)
    }

    internal fun sanitizeDialNumber(rawNumber: String): String {
        val withoutControl = buildString(rawNumber.length) {
            for (ch in rawNumber) {
                if (ch >= ' ' && ch != '\u007F') append(ch)
            }
        }.trim()
        if (withoutControl.isEmpty()) return ""

        val canonical = PhoneNormalizer.canonicalDialString(withoutControl)
        val filtered = buildString(canonical.length) {
            for (ch in canonical) {
                if (ch.isDigit() || ch in DIALABLE_EXTRA_CHARS) append(ch)
            }
        }
        return if (filtered.any(Char::isDigit)) filtered else ""
    }

    private fun tryTelecomPlaceCall(
        context: Context,
        telUri: Uri,
        phoneAccountHandle: PhoneAccountHandle?
    ): Boolean {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CALL_PHONE
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return try {
            val telecomManager = context.getSystemService(TelecomManager::class.java)
                ?: return false
            val extras = Bundle().apply {
                if (phoneAccountHandle != null) {
                    putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, phoneAccountHandle)
                }
            }
            telecomManager.placeCall(telUri, extras)
            true
        } catch (_: SecurityException) {
            false
        } catch (_: RuntimeException) {
            false
        }
    }

    private fun tryActionCall(
        context: Context,
        telUri: Uri,
        phoneAccountHandle: PhoneAccountHandle?
    ): Boolean {
        val intent = Intent(Intent.ACTION_CALL, telUri).apply {
            if (phoneAccountHandle != null) {
                putExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, phoneAccountHandle)
            }
        }
        return startIntentSafely(context, intent)
    }

    private fun tryActionDial(context: Context, telUri: Uri): Boolean {
        val intent = Intent(Intent.ACTION_DIAL, telUri)
        return startIntentSafely(context, intent)
    }

    private fun startIntentSafely(context: Context, intent: Intent): Boolean {
        return runCatching {
            if (context !is Activity) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
