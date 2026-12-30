package team.pharos.messages

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element

class MessagesManifestAndComplianceTest {

    @Test
    fun mainManifestDeclaresFullRoleSmsContract() {
        val manifestFile = resolveExistingFile(
            "src/main/AndroidManifest.xml",
            "app-messages/src/main/AndroidManifest.xml"
        )
        val document = parseXml(manifestFile)

        val applications = document.getElementsByTagName("application")
        assertTrue("Missing <application> element", applications.length > 0)
        val application = applications.item(0) as Element
        assertEquals(
            "application must set android:allowBackup=\"false\"",
            "false",
            application.getAttributeNS(ANDROID_NS, "allowBackup")
        )

        val mainActivity = findComponent(document, "activity", ".MainActivity")
        assertNotNull("MainActivity declaration missing in AndroidManifest.xml", mainActivity)
        assertEquals(
            "MainActivity must use launchMode=\"singleTop\"",
            "singleTop",
            mainActivity!!.getAttributeNS(ANDROID_NS, "launchMode")
        )

        val expectedSchemes = setOf("sms", "smsto", "mms", "mmsto")
        val activityFilters = childElements(mainActivity, "intent-filter")
        val requiredActions = listOf(
            "android.intent.action.SEND",
            "android.intent.action.SENDTO",
            "android.intent.action.VIEW"
        )
        for (action in requiredActions) {
            val matchingSchemes = activityFilters
                .filter { filterHasAction(it, action) && filterHasCategory(it, CATEGORY_DEFAULT) }
                .flatMap(::filterSchemes)
                .toSet()
            val missingSchemes = expectedSchemes - matchingSchemes
            assertTrue(
                "MainActivity intent-filter for $action missing schemes: $missingSchemes",
                missingSchemes.isEmpty()
            )
        }

        val smsDeliverReceiver = findComponentWithAction(
            document = document,
            tagName = "receiver",
            action = "android.provider.Telephony.SMS_DELIVER"
        )
        assertNotNull("Receiver for SMS_DELIVER missing", smsDeliverReceiver)
        assertEquals("true", smsDeliverReceiver!!.getAttributeNS(ANDROID_NS, "exported"))
        assertEquals(
            "android.permission.BROADCAST_SMS",
            smsDeliverReceiver.getAttributeNS(ANDROID_NS, "permission")
        )

        val wapPushReceiver = findComponentWithAction(
            document = document,
            tagName = "receiver",
            action = "android.provider.Telephony.WAP_PUSH_DELIVER"
        )
        assertNotNull("Receiver for WAP_PUSH_DELIVER missing", wapPushReceiver)
        assertEquals("true", wapPushReceiver!!.getAttributeNS(ANDROID_NS, "exported"))
        assertEquals(
            "android.permission.BROADCAST_WAP_PUSH",
            wapPushReceiver.getAttributeNS(ANDROID_NS, "permission")
        )
        val wapMimeTypes = childElements(wapPushReceiver, "intent-filter")
            .filter { filterHasAction(it, "android.provider.Telephony.WAP_PUSH_DELIVER") }
            .flatMap(::filterMimeTypes)
            .toSet()
        assertTrue(
            "WAP_PUSH_DELIVER filter must declare mimeType application/vnd.wap.mms-message",
            "application/vnd.wap.mms-message" in wapMimeTypes
        )

        val respondService = findComponentWithAction(
            document = document,
            tagName = "service",
            action = "android.intent.action.RESPOND_VIA_MESSAGE"
        )
        assertNotNull("Service for RESPOND_VIA_MESSAGE missing", respondService)
        assertEquals("true", respondService!!.getAttributeNS(ANDROID_NS, "exported"))
        assertEquals(
            "android.permission.SEND_RESPOND_VIA_MESSAGE",
            respondService.getAttributeNS(ANDROID_NS, "permission")
        )
        val serviceSchemes = childElements(respondService, "intent-filter")
            .filter { filterHasAction(it, "android.intent.action.RESPOND_VIA_MESSAGE") }
            .flatMap(::filterSchemes)
            .toSet()
        assertTrue(
            "RESPOND_VIA_MESSAGE service missing schemes: ${expectedSchemes - serviceSchemes}",
            expectedSchemes.all { it in serviceSchemes }
        )

        val queriedPackages = collectQueriedPackages(document)
        val expectedQueries = setOf("team.pharos.contacts", "team.pharos.dialer")
        assertTrue(
            "Missing required <queries> packages: ${expectedQueries - queriedPackages}",
            expectedQueries.all { it in queriedPackages }
        )
    }

    @Test
    fun mainManifestHasZeroNetworkPermissions() {
        val manifestFile = resolveExistingFile(
            "src/main/AndroidManifest.xml",
            "app-messages/src/main/AndroidManifest.xml"
        )
        val declared = collectUsesPermissions(parseXml(manifestFile))
        val foundForbidden = declared.intersect(NETWORK_PERMISSIONS)
        assertTrue(
            "Network permissions are forbidden in main manifest: $foundForbidden",
            foundForbidden.isEmpty()
        )
    }

    @Test
    fun offlineManifestRemovesNetworkPermissions() {
        val offlineManifest = resolveExistingFile(
            "src/offline/AndroidManifest.xml",
            "app-messages/src/offline/AndroidManifest.xml"
        )
        val document = parseXml(offlineManifest)
        val permissions = document.getElementsByTagName("uses-permission")
        val removed = mutableSetOf<String>()
        for (i in 0 until permissions.length) {
            val element = permissions.item(i) as? Element ?: continue
            val name = element.getAttributeNS(ANDROID_NS, "name")
            if (name in NETWORK_PERMISSIONS) {
                assertEquals(
                    "Offline manifest must strip $name with tools:node=\"remove\"",
                    "remove",
                    element.getAttributeNS(TOOLS_NS, "node")
                )
                removed.add(name)
            }
        }
        assertEquals(NETWORK_PERMISSIONS, removed)
    }

    @Test
    fun buildGradleDisablesDependenciesInfo() {
        val gradleText = resolveExistingFile(
            "build.gradle",
            "app-messages/build.gradle"
        ).readText(Charsets.UTF_8)

        val dependenciesInfoMatch = Regex(
            """dependenciesInfo\s*\{([^}]*)\}""",
            setOf(RegexOption.DOT_MATCHES_ALL)
        ).find(gradleText)
        assertNotNull("Missing dependenciesInfo block in app-messages/build.gradle", dependenciesInfoMatch)
        val infoBody = dependenciesInfoMatch!!.groupValues[1]
        assertTrue(
            "dependenciesInfo must set includeInApk = false",
            Regex("""includeInApk\s*=?\s*false""").containsMatchIn(infoBody)
        )
        assertTrue(
            "dependenciesInfo must set includeInBundle = false",
            Regex("""includeInBundle\s*=?\s*false""").containsMatchIn(infoBody)
        )
        assertTrue(
            "app-messages/build.gradle must declare versionCode 4",
            Regex("""(?m)^\s*versionCode\s*=?\s*4\b""").containsMatchIn(gradleText)
        )
        assertTrue(
            "app-messages/build.gradle must declare versionName '2.2.0'",
            Regex("""(?m)^\s*versionName\s*=?\s*['"]2\.2\.0['"]""").containsMatchIn(gradleText)
        )
    }

    @Test
    fun notificationHelperEnforcesLockScreenPrivacy() {
        val helperText = resolveExistingFile(
            "src/main/java/team/pharos/messages/receiver/SmsNotificationHelper.kt",
            "app-messages/src/main/java/team/pharos/messages/receiver/SmsNotificationHelper.kt"
        ).readText(Charsets.UTF_8)
        val actionReceiverText = resolveExistingFile(
            "src/main/java/team/pharos/messages/receiver/SmsActionReceiver.kt",
            "app-messages/src/main/java/team/pharos/messages/receiver/SmsActionReceiver.kt"
        ).readText(Charsets.UTF_8)

        assertTrue(
            "SmsNotificationHelper.kt must use VISIBILITY_PRIVATE",
            helperText.contains("VISIBILITY_PRIVATE")
        )
        assertTrue(
            "SmsNotificationHelper.kt must call setPublicVersion",
            helperText.contains("setPublicVersion")
        )
        assertTrue(
            "SmsNotificationHelper.kt or SmsActionReceiver.kt must mark OTP clipboard data EXTRA_IS_SENSITIVE",
            helperText.contains("EXTRA_IS_SENSITIVE") || actionReceiverText.contains("EXTRA_IS_SENSITIVE")
        )
    }

    @Test
    fun helpGuideAndUpdaterAreWiredCorrectly() {
        val helpGuideFile = resolveExistingFile(
            "src/main/java/team/pharos/messages/ui/MessagesHelpGuideScreen.kt",
            "app-messages/src/main/java/team/pharos/messages/ui/MessagesHelpGuideScreen.kt"
        )
        val helpGuideText = helpGuideFile.readText(Charsets.UTF_8)
        assertTrue(
            "MessagesHelpGuideScreen.kt must use PharosHelpGuideScreen",
            helpGuideText.contains("PharosHelpGuideScreen")
        )

        val navText = resolveExistingFile(
            "src/main/java/team/pharos/messages/ui/PharosMessagesNav.kt",
            "app-messages/src/main/java/team/pharos/messages/ui/PharosMessagesNav.kt"
        ).readText(Charsets.UTF_8)
        val requiredNavTokens = listOf(
            "\"PharosMessages\"",
            "GitHubReleaseUpdateChecker",
            "PersistentNetworkAudit",
            "PharosUpdateChangelogDialog",
            "validateGitHubReleaseUrl"
        )
        val missingNavTokens = requiredNavTokens.filterNot { navText.contains(it) }
        assertTrue(
            "PharosMessagesNav.kt missing required updater/audit references: $missingNavTokens",
            missingNavTokens.isEmpty()
        )

        val settingsText = resolveExistingFile(
            "src/main/java/team/pharos/messages/ui/MessagesSettingsScreen.kt",
            "app-messages/src/main/java/team/pharos/messages/ui/MessagesSettingsScreen.kt"
        ).readText(Charsets.UTF_8)
        assertTrue(
            "MessagesSettingsScreen.kt must reference PharosUpdatesSettingsSection",
            settingsText.contains("PharosUpdatesSettingsSection")
        )
        assertTrue(
            "MessagesSettingsScreen.kt must reference SupportLinks.DONATION_URL or https://app.lava.top/pharosteam",
            settingsText.contains("SupportLinks.DONATION_URL") || settingsText.contains("https://app.lava.top/pharosteam")
        )
    }

    @Test
    fun linkSafetyAndScreensHaveZeroWebViewOrTelemetry() {
        val javaRoot = resolveExistingFile(
            "src/main/java",
            "app-messages/src/main/java"
        )
        val sdkForbidden = Regex(
            """(android\.webkit\.WebView|com\.google\.firebase|FirebaseAnalytics|FirebaseCrashlytics|\bcrashlytics\b)""",
            RegexOption.IGNORE_CASE
        )
        val proseSafeWordForbidden = Regex(
            """\b(WebView|firebase|analytics|crashlytics)\b""",
            RegexOption.IGNORE_CASE
        )
        val networkForbidden = Regex(
            """\b(okhttp\w*|HttpURLConnection)\b""",
            RegexOption.IGNORE_CASE
        )
        val sourceExtensions = setOf("kt", "java")

        val offenders = mutableListOf<String>()
        javaRoot.walkTopDown()
            .filter { it.isFile && it.extension.lowercase() in sourceExtensions }
            .forEach { file ->
                val relPath = file.relativeTo(javaRoot).invariantSeparatorsPath
                val content = file.readText(Charsets.UTF_8)
                val sdkMatch = sdkForbidden.find(content)
                if (sdkMatch != null) {
                    offenders.add("$relPath: forbidden SDK '${sdkMatch.value}'")
                }
                if (!relPath.endsWith("MessagesHelpGuideScreen.kt")) {
                    val codeOnly = content.lines()
                        .filterNot { it.trimStart().startsWith("//") || it.trimStart().startsWith("*") }
                        .joinToString("\n")
                    val globalMatch = proseSafeWordForbidden.find(codeOnly)
                    if (globalMatch != null) {
                        offenders.add("$relPath: forbidden '${globalMatch.value}'")
                    }
                }
                val isCoreOrUi = relPath.contains("/core/") || relPath.contains("/ui/")
                if (isCoreOrUi) {
                    val netMatch = networkForbidden.find(content)
                    if (netMatch != null) {
                        offenders.add("$relPath: forbidden network symbol '${netMatch.value}' in core/ui")
                    }
                }
            }

        assertTrue(
            "Found forbidden WebView, telemetry, or core/ui networking references: $offenders",
            offenders.isEmpty()
        )
    }

    @Test
    fun enAndRuStringsAndPluralsHaveStrictParity() {
        val enStrings = extractStringMap(
            resolveExistingFile("src/main/res/values/strings.xml", "app-messages/src/main/res/values/strings.xml")
        )
        val ruStrings = extractStringMap(
            resolveExistingFile("src/main/res/values-ru/strings.xml", "app-messages/src/main/res/values-ru/strings.xml")
        )

        val missingStringsInRu = enStrings.keys - ruStrings.keys
        val extraStringsInRu = ruStrings.keys - enStrings.keys
        assertTrue(
            "strings.xml key mismatch — missingInRu=$missingStringsInRu, extraInRu=$extraStringsInRu",
            missingStringsInRu.isEmpty() && extraStringsInRu.isEmpty()
        )

        val stringFormatMismatches = mutableListOf<String>()
        for ((key, enValue) in enStrings) {
            val ruValue = ruStrings[key] ?: continue
            val enSpecs = extractFormatSpecifiers(enValue)
            val ruSpecs = extractFormatSpecifiers(ruValue)
            if (enSpecs != ruSpecs) {
                stringFormatMismatches.add("$key: en=$enSpecs ru=$ruSpecs")
            }
        }
        assertTrue(
            "strings.xml format specifier mismatches: $stringFormatMismatches",
            stringFormatMismatches.isEmpty()
        )

        val enPlurals = extractPluralsMap(
            resolveExistingFile("src/main/res/values/plurals.xml", "app-messages/src/main/res/values/plurals.xml")
        )
        val ruPlurals = extractPluralsMap(
            resolveExistingFile("src/main/res/values-ru/plurals.xml", "app-messages/src/main/res/values-ru/plurals.xml")
        )

        val missingPluralsInRu = enPlurals.keys - ruPlurals.keys
        val extraPluralsInRu = ruPlurals.keys - enPlurals.keys
        assertTrue(
            "plurals.xml key mismatch — missingInRu=$missingPluralsInRu, extraInRu=$extraPluralsInRu",
            missingPluralsInRu.isEmpty() && extraPluralsInRu.isEmpty()
        )

        val pluralFormatMismatches = mutableListOf<String>()
        for ((key, enItems) in enPlurals) {
            val ruItems = ruPlurals[key] ?: continue
            val fallbackEn = enItems["other"] ?: enItems.values.firstOrNull().orEmpty()
            for ((quantity, ruValue) in ruItems) {
                val enValue = enItems[quantity] ?: fallbackEn
                val enSpecs = extractFormatSpecifiers(enValue)
                val ruSpecs = extractFormatSpecifiers(ruValue)
                if (enSpecs != ruSpecs) {
                    pluralFormatMismatches.add("$key[$quantity]: en=$enSpecs ru=$ruSpecs")
                }
            }
        }
        assertTrue(
            "plurals.xml format specifier mismatches: $pluralFormatMismatches",
            pluralFormatMismatches.isEmpty()
        )
    }

    @Test
    fun sourceAndResourcesContainZeroAiMentions() {
        val moduleRoot = resolveModuleRoot()
        val forbiddenTerms = listOf(
            "cl" + "aude",
            "anthr" + "opic",
            "chat" + "gpt",
            "open" + "ai",
            "gem" + "ini",
            "co" + "pilot",
            "co-" + "authored-by",
            "a" + "i-generated"
        )
        val forbiddenPattern = Regex(
            """\b(?:${forbiddenTerms.joinToString("|") { Regex.escape(it) }})\b""",
            RegexOption.IGNORE_CASE
        )
        val textExtensions = setOf(
            "kt", "java", "xml", "pro", "md", "txt", "json", "gradle", "kts", "properties", "yml", "yaml"
        )

        val offenders = mutableListOf<String>()
        moduleRoot.walkTopDown()
            .onEnter { dir -> dir == moduleRoot || dir.name != "build" }
            .filter { it.isFile && it.extension.lowercase() in textExtensions }
            .forEach { file ->
                val match = forbiddenPattern.find(file.readText(Charsets.UTF_8))
                if (match != null) {
                    offenders.add("${file.relativeTo(moduleRoot).invariantSeparatorsPath}: '${match.value}'")
                }
            }

        assertTrue(
            "Found disallowed references in app-messages sources/resources: $offenders",
            offenders.isEmpty()
        )
    }

    private fun resolveModuleRoot(): File {
        val fromRepoRoot = File("app-messages")
        if (File(fromRepoRoot, "build.gradle").isFile && File(fromRepoRoot, "src/main/AndroidManifest.xml").isFile) {
            return fromRepoRoot
        }
        val current = File(".")
        if (File(current, "build.gradle").isFile && File(current, "src/main/AndroidManifest.xml").isFile) {
            return current
        }
        error("Unable to locate app-messages module root from cwd=${current.absolutePath}")
    }

    private fun resolveExistingFile(vararg candidates: String): File =
        candidates.map(::File).firstOrNull(File::exists)
            ?: error("None of the expected paths exist: ${candidates.joinToString()}")

    private fun findComponent(document: Document, tagName: String, expectedName: String): Element? {
        val elements = document.getElementsByTagName(tagName)
        for (i in 0 until elements.length) {
            val element = elements.item(i) as? Element ?: continue
            val name = element.getAttributeNS(ANDROID_NS, "name")
            if (name == expectedName || name.endsWith(expectedName)) {
                return element
            }
        }
        return null
    }

    private fun findComponentWithAction(document: Document, tagName: String, action: String): Element? {
        val elements = document.getElementsByTagName(tagName)
        for (i in 0 until elements.length) {
            val element = elements.item(i) as? Element ?: continue
            if (childElements(element, "intent-filter").any { filterHasAction(it, action) }) {
                return element
            }
        }
        return null
    }

    private fun childElements(parent: Element, tagName: String): List<Element> {
        val children = parent.childNodes
        val result = mutableListOf<Element>()
        for (i in 0 until children.length) {
            val element = children.item(i) as? Element ?: continue
            if (element.tagName == tagName) {
                result.add(element)
            }
        }
        return result
    }

    private fun filterHasAction(filter: Element, expectedAction: String): Boolean =
        childElements(filter, "action").any { it.getAttributeNS(ANDROID_NS, "name") == expectedAction }

    private fun filterHasCategory(filter: Element, expectedCategory: String): Boolean =
        childElements(filter, "category").any { it.getAttributeNS(ANDROID_NS, "name") == expectedCategory }

    private fun filterSchemes(filter: Element): List<String> =
        childElements(filter, "data")
            .map { it.getAttributeNS(ANDROID_NS, "scheme") }
            .filter(String::isNotBlank)

    private fun filterMimeTypes(filter: Element): List<String> =
        childElements(filter, "data")
            .map { it.getAttributeNS(ANDROID_NS, "mimeType") }
            .filter(String::isNotBlank)

    private fun collectUsesPermissions(document: Document): Set<String> {
        val result = mutableSetOf<String>()
        val permissions = document.getElementsByTagName("uses-permission")
        for (i in 0 until permissions.length) {
            val element = permissions.item(i) as? Element ?: continue
            val name = element.getAttributeNS(ANDROID_NS, "name")
            if (name.isNotBlank()) result.add(name)
        }
        return result
    }

    private fun collectQueriedPackages(document: Document): Set<String> {
        val result = mutableSetOf<String>()
        val queriesNodes = document.getElementsByTagName("queries")
        for (i in 0 until queriesNodes.length) {
            val queriesElement = queriesNodes.item(i) as? Element ?: continue
            for (pkg in childElements(queriesElement, "package")) {
                val name = pkg.getAttributeNS(ANDROID_NS, "name")
                if (name.isNotBlank()) result.add(name)
            }
        }
        return result
    }

    private fun extractStringMap(xmlFile: File): Map<String, String> {
        val document = parseXml(xmlFile)
        val nodes = document.getElementsByTagName("string")
        val map = linkedMapOf<String, String>()
        for (i in 0 until nodes.length) {
            val element = nodes.item(i) as? Element ?: continue
            val name = element.getAttribute("name")
            if (name.isNotBlank()) {
                map[name] = element.textContent.orEmpty()
            }
        }
        return map
    }

    private fun extractPluralsMap(xmlFile: File): Map<String, Map<String, String>> {
        val document = parseXml(xmlFile)
        val nodes = document.getElementsByTagName("plurals")
        val result = linkedMapOf<String, Map<String, String>>()
        for (i in 0 until nodes.length) {
            val element = nodes.item(i) as? Element ?: continue
            val name = element.getAttribute("name")
            if (name.isBlank()) continue
            val items = linkedMapOf<String, String>()
            for (item in childElements(element, "item")) {
                val quantity = item.getAttribute("quantity")
                if (quantity.isNotBlank()) {
                    items[quantity] = item.textContent.orEmpty()
                }
            }
            result[name] = items
        }
        return result
    }

    private fun extractFormatSpecifiers(value: String): List<String> =
        FORMAT_SPECIFIER_REGEX
            .findAll(value.replace("%%", ""))
            .map { it.value }
            .sorted()
            .toList()

    private fun parseXml(file: File): Document {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        }
        return factory.newDocumentBuilder().parse(file)
    }

    private companion object {
        const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
        const val TOOLS_NS = "http://schemas.android.com/tools"
        const val CATEGORY_DEFAULT = "android.intent.category.DEFAULT"
        val NETWORK_PERMISSIONS = setOf(
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE"
        )
        val FORMAT_SPECIFIER_REGEX = Regex("""%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[a-zA-Z]""")
    }
}
