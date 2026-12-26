package team.pharos.interop

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build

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
        val primaryIntent = buildIntent(link, useUnifiedScheme = true)
        val intentToStart = if (primaryIntent.resolveActivity(packageManager) != null) {
            primaryIntent
        } else {
            val fallbackIntent = buildIntent(link, useUnifiedScheme = false)
            if (fallbackIntent.resolveActivity(packageManager) != null) {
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
        val target = phoneOrThreadId?.trim()?.takeIf { it.isNotEmpty() }
        val opened = try {
            open(context, PharosDeepLink.OpenSmsThread(phoneOrThreadId = target))
        } catch (_: IllegalArgumentException) {
            false
        }
        return if (opened) true else launchSmsFallback(context, phone = target, body = null)
    }

    fun composeSms(context: Context, phone: String? = null, body: String? = null): Boolean {
        val cleanPhone = phone?.trim()?.takeIf { it.isNotEmpty() }
        val cleanBody = body?.takeIf { it.isNotEmpty() }
        val opened = try {
            open(context, PharosDeepLink.ComposeSms(phone = cleanPhone, body = cleanBody))
        } catch (_: IllegalArgumentException) {
            false
        }
        return if (opened) true else launchSmsFallback(context, phone = cleanPhone, body = cleanBody)
    }

    fun createNote(
        context: Context,
        title: String? = null,
        body: String? = null,
        tags: String? = null,
        label: String? = null,
        contactRef: String? = null
    ): Boolean {
        val link = PharosDeepLink.CreateNote(
            title = PharosDeepLinkParser.sanitizeBoundedParam(title),
            body = PharosDeepLinkParser.sanitizeBoundedParam(body),
            tags = PharosDeepLinkParser.sanitizeBoundedParam(tags),
            label = PharosDeepLinkParser.sanitizeBoundedParam(label),
            contactRef = PharosDeepLinkParser.sanitizeBoundedParam(contactRef)
        )
        return try {
            open(context, link)
        } catch (_: IllegalArgumentException) {
            false
        }
    }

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

    fun dialNumber(context: Context, phone: String): Boolean {
        val link = buildDialNumberLink(phone) ?: return false
        if (openSafely(context, link)) return true
        return launchDialFallback(context, link.phone)
    }

    fun openClockTab(context: Context, tab: String = DEFAULT_CLOCK_TAB): Boolean =
        openSafely(context, buildOpenClockTabLink(tab))

    fun openFilesPath(context: Context, relativePath: String? = null): Boolean {
        val link = buildOpenFilesPathLink(relativePath) ?: return false
        return openSafely(context, link)
    }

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

    internal fun buildDialNumberLink(phone: String): PharosDeepLink.DialNumber? {
        val cleaned = PharosDeepLinkParser.sanitizeBoundedParam(phone) ?: return null
        return PharosDeepLink.DialNumber(phone = cleaned)
    }

    internal fun buildOpenClockTabLink(tab: String = DEFAULT_CLOCK_TAB): PharosDeepLink.OpenClockTab {
        val sanitizedTab = PharosDeepLinkParser.sanitizeBoundedParam(tab) ?: DEFAULT_CLOCK_TAB
        return PharosDeepLink.OpenClockTab(tab = sanitizedTab)
    }

    internal fun buildOpenFilesPathLink(relativePath: String? = null): PharosDeepLink.OpenFilesPath? {
        val sanitized = PharosDeepLinkParser.sanitizeBoundedParam(relativePath)
        if (sanitized != null && !PharosDeepLinkParser.isSafeRelativePath(sanitized)) {
            return null
        }
        return PharosDeepLink.OpenFilesPath(relativePath = sanitized)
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
        val fallbackIntent = Intent(
            Intent.ACTION_DIAL,
            Uri.parse("tel:${Uri.encode(cleanedPhone, "+#*,;")}")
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
        val smsUri = if (phone != null) {
            Uri.parse("smsto:${Uri.encode(phone, "+")}")
        } else {
            Uri.parse("smsto:")
        }
        val fallbackIntent = Intent(Intent.ACTION_SENDTO, smsUri)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!body.isNullOrEmpty()) {
            fallbackIntent.putExtra("sms_body", body)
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
