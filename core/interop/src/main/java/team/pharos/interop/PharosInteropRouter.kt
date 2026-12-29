package team.pharos.interop

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import java.util.Locale

object PharosInteropRouter {
    private const val DEFAULT_CLOCK_TAB = "alarms"

    fun buildIntent(link: PharosDeepLink, useUnifiedScheme: Boolean = true): Intent {
        val uri = if (useUnifiedScheme) {
            PharosDeepLinkParser.toUnifiedUri(link)
        } else {
            PharosDeepLinkParser.toAppUri(link)
        }
        return Intent(Intent.ACTION_VIEW, Uri.parse(uri))
            .setPackage(link.app.packageId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun isAppInstalled(context: Context, app: PharosSuiteApp): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    app.packageId,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(app.packageId, 0)
            }
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    fun open(context: Context, link: PharosDeepLink): Boolean {
        val packageManager = context.packageManager
        val primaryIntent = tryBuildIntent(link, useUnifiedScheme = true)
        val intentToStart = if (primaryIntent != null && primaryIntent.resolveActivity(packageManager) != null) {
            primaryIntent
        } else {
            val fallbackIntent = tryBuildIntent(link, useUnifiedScheme = false)
            if (fallbackIntent != null && fallbackIntent.resolveActivity(packageManager) != null) {
                fallbackIntent
            } else {
                return false
            }
        }
        return try {
            context.startActivity(intentToStart)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    fun openSmsThread(context: Context, phoneOrThreadId: String? = null): Boolean {
        val link = buildOpenSmsThreadLink(phoneOrThreadId)
        return if (openSafely(context, link)) true else launchSmsFallback(context, phone = link.phoneOrThreadId, body = null)
    }

    fun composeSms(context: Context, phone: String? = null, body: String? = null): Boolean {
        val link = buildComposeSmsLink(phone = phone, body = body)
        return if (openSafely(context, link)) true else launchSmsFallback(context, phone = link.phone, body = link.body)
    }

    fun createNote(
        context: Context,
        title: String? = null,
        body: String? = null,
        tags: String? = null,
        label: String? = null,
        contactRef: String? = null
    ): Boolean = openSafely(
        context,
        buildCreateNoteLink(
            title = title,
            body = body,
            tags = tags,
            label = label,
            contactRef = contactRef
        )
    )

    fun createCalendarEvent(
        context: Context,
        title: String? = null,
        epochDay: Long? = null
    ): Boolean = openSafely(context, buildCreateCalendarEventLink(title = title, epochDay = epochDay))

    fun openOrCreateContact(
        context: Context,
        contactRef: String? = null,
        name: String? = null,
        phone: String? = null
    ): Boolean = openSafely(
        context,
        buildOpenOrCreateContactLink(contactRef = contactRef, name = name, phone = phone)
    )

    fun dialNumber(context: Context, phone: String?): Boolean {
        val link = buildDialNumberLink(phone) ?: return false
        if (openSafely(context, link)) return true
        return launchDialFallback(context, link.phone)
    }

    fun openClockTab(context: Context, tab: String? = DEFAULT_CLOCK_TAB): Boolean =
        openSafely(context, buildOpenClockTabLink(tab))

    fun openFilesPath(context: Context, relativePath: String? = null): Boolean {
        val link = buildOpenFilesPathLink(relativePath) ?: return false
        return openSafely(context, link)
    }

    fun openSuiteApp(context: Context, appId: String? = null): Boolean {
        val link = buildOpenSuiteAppLink(appId) ?: return false
        return openSafely(context, link)
    }

    internal fun buildCreateNoteLink(
        title: String? = null,
        body: String? = null,
        tags: String? = null,
        label: String? = null,
        contactRef: String? = null
    ): PharosDeepLink.CreateNote = PharosDeepLink.CreateNote(
        title = PharosDeepLinkParser.sanitizeBoundedParam(title),
        body = PharosDeepLinkParser.sanitizeBoundedParam(body),
        tags = PharosDeepLinkParser.sanitizeBoundedParam(tags),
        label = PharosDeepLinkParser.sanitizeBoundedParam(label),
        contactRef = PharosDeepLinkParser.sanitizeBoundedParam(contactRef)
    )

    internal fun buildCreateCalendarEventLink(
        title: String? = null,
        epochDay: Long? = null
    ): PharosDeepLink.CreateCalendarEvent = PharosDeepLink.CreateCalendarEvent(
        title = PharosDeepLinkParser.sanitizeBoundedParam(title),
        epochDay = epochDay
    )

    internal fun buildOpenOrCreateContactLink(
        contactRef: String? = null,
        name: String? = null,
        phone: String? = null
    ): PharosDeepLink {
        val sanitizedRef = PharosDeepLinkParser.sanitizeBoundedParam(contactRef)
        return if (sanitizedRef != null) {
            PharosDeepLink.OpenContact(contactLookupOrId = sanitizedRef)
        } else {
            PharosDeepLink.CreateContact(
                phone = PharosDeepLinkParser.sanitizeBoundedParam(phone),
                name = PharosDeepLinkParser.sanitizeBoundedParam(name)
            )
        }
    }

    internal fun buildOpenSmsThreadLink(phoneOrThreadId: String? = null): PharosDeepLink.OpenSmsThread =
        PharosDeepLink.OpenSmsThread(
            phoneOrThreadId = PharosDeepLinkParser.sanitizeBoundedParam(phoneOrThreadId)
        )

    internal fun buildComposeSmsLink(
        phone: String? = null,
        body: String? = null
    ): PharosDeepLink.ComposeSms = PharosDeepLink.ComposeSms(
        phone = PharosDeepLinkParser.sanitizeBoundedParam(phone),
        body = PharosDeepLinkParser.sanitizeBoundedParam(body)
    )

    internal fun buildDialNumberLink(phone: String?): PharosDeepLink.DialNumber? {
        val cleaned = PharosDeepLinkParser.sanitizeDialablePhone(phone) ?: return null
        return PharosDeepLink.DialNumber(phone = cleaned)
    }

    internal fun buildOpenClockTabLink(tab: String? = DEFAULT_CLOCK_TAB): PharosDeepLink.OpenClockTab {
        val sanitizedTab = PharosDeepLinkParser.sanitizeBoundedParam(tab) ?: DEFAULT_CLOCK_TAB
        return PharosDeepLink.OpenClockTab(tab = sanitizedTab)
    }

    internal fun buildOpenFilesPathLink(relativePath: String? = null): PharosDeepLink.OpenFilesPath? {
        if (relativePath == null) return PharosDeepLink.OpenFilesPath(relativePath = null)
        if (relativePath.any(PharosDeepLinkParser::isUnsafeControlOrBidiChar)) return null
        if (PharosDeepLinkParser.hasLoneSurrogate(relativePath)) return null
        val trimmed = relativePath.trim(' ')
        if (trimmed.isEmpty()) return PharosDeepLink.OpenFilesPath(relativePath = null)
        if (PharosDeepLinkParser.sanitizeBoundedParam(trimmed) != trimmed) return null
        if (!PharosDeepLinkParser.isSafeRelativePath(trimmed)) return null
        return PharosDeepLink.OpenFilesPath(relativePath = trimmed)
    }

    internal fun buildOpenSuiteAppLink(appId: String? = null): PharosDeepLink.OpenSuiteApp? {
        if (appId == null) return PharosDeepLink.OpenSuiteApp(appId = null)
        if (appId.any(PharosDeepLinkParser::isUnsafeControlOrBidiChar)) return null
        if (PharosDeepLinkParser.hasLoneSurrogate(appId)) return null
        val trimmed = appId.trim()
        if (trimmed.isEmpty()) return PharosDeepLink.OpenSuiteApp(appId = null)
        if (!PharosDeepLinkParser.isAscii(trimmed)) return null
        val normalized = trimmed.lowercase(Locale.ROOT)
        if (!PharosDeepLinkParser.isSafeSuiteAppId(normalized)) return null
        return PharosDeepLink.OpenSuiteApp(appId = normalized)
    }

    private fun tryBuildIntent(link: PharosDeepLink, useUnifiedScheme: Boolean): Intent? = try {
        buildIntent(link, useUnifiedScheme)
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun openSafely(context: Context, link: PharosDeepLink): Boolean = try {
        open(context, link)
    } catch (_: IllegalArgumentException) {
        false
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private fun launchDialFallback(context: Context, cleanedPhone: String): Boolean {
        val safePhone = PharosDeepLinkParser.sanitizeDialablePhone(cleanedPhone) ?: return false
        val fallbackIntent = Intent(
            Intent.ACTION_DIAL,
            Uri.parse("tel:${Uri.encode(safePhone, "+")}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(fallbackIntent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private fun launchSmsFallback(context: Context, phone: String?, body: String?): Boolean {
        val safePhone = PharosDeepLinkParser.sanitizeBoundedParam(phone)
        val safeBody = PharosDeepLinkParser.sanitizeBoundedParam(body)
        val smsUri = if (safePhone != null) {
            Uri.parse("smsto:${Uri.encode(safePhone, "+")}")
        } else {
            Uri.parse("smsto:")
        }
        val fallbackIntent = Intent(Intent.ACTION_SENDTO, smsUri)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!safeBody.isNullOrEmpty()) {
            fallbackIntent.putExtra("sms_body", safeBody)
        }
        return try {
            context.startActivity(fallbackIntent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}
