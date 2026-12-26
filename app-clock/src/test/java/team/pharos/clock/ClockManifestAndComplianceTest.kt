package team.pharos.clock

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element

class ClockManifestAndComplianceTest {

    @Test
    fun mainManifest_disablesBackupUsesSingleTopRegistersAlarmComponentsAndOmitsForbiddenPermissions() {
        val manifestFile = resolveExistingFile(
            "src/main/AndroidManifest.xml",
            "app-clock/src/main/AndroidManifest.xml"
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
            "singleTop",
            mainActivity?.getAttributeNS(ANDROID_NS, "launchMode")
        )

        val ringingService = findComponent(document, "service", ".alarm.AlarmRingingService")
        assertNotNull("AlarmRingingService declaration missing in AndroidManifest.xml", ringingService)
        assertEquals(
            "mediaPlayback",
            ringingService?.getAttributeNS(ANDROID_NS, "foregroundServiceType")
        )

        val ringingActivity = findComponent(document, "activity", ".alarm.AlarmRingingActivity")
        assertNotNull("AlarmRingingActivity declaration missing in AndroidManifest.xml", ringingActivity)
        assertEquals(
            "true",
            ringingActivity?.getAttributeNS(ANDROID_NS, "showWhenLocked")
        )
        assertEquals(
            "true",
            ringingActivity?.getAttributeNS(ANDROID_NS, "turnScreenOn")
        )

        val timerAlertReceiver = findComponent(document, "receiver", ".alarm.TimerAlertReceiver")
        assertNotNull("TimerAlertReceiver declaration missing in AndroidManifest.xml", timerAlertReceiver)

        val receiverActions = collectReceiverIntentActions(document)
        val requiredReceiverActions = setOf(
            "android.intent.action.MY_PACKAGE_REPLACED",
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"
        )
        val missingActions = requiredReceiverActions - receiverActions
        assertTrue(
            "Missing required receiver intent actions in main manifest: $missingActions",
            missingActions.isEmpty()
        )

        val declaredPermissions = collectUsesPermissions(document)
        val forbiddenPermissions = setOf(
            "android.permission.USE_EXACT_ALARM",
            "android.permission.MANAGE_EXTERNAL_STORAGE",
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE"
        )
        val foundForbidden = declaredPermissions.intersect(forbiddenPermissions)
        assertTrue(
            "Forbidden permissions found in main manifest: $foundForbidden",
            foundForbidden.isEmpty()
        )
    }

    @Test
    fun offlineManifest_removesNetworkPermissionsViaToolsNodeRemove() {
        val offlineManifest = resolveExistingFile(
            "src/offline/AndroidManifest.xml",
            "app-clock/src/offline/AndroidManifest.xml"
        )
        val document = parseXml(offlineManifest)
        val permissions = document.getElementsByTagName("uses-permission")
        val restricted = setOf(
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE"
        )
        val removed = mutableSetOf<String>()
        for (i in 0 until permissions.length) {
            val element = permissions.item(i) as? Element ?: continue
            val name = element.getAttributeNS(ANDROID_NS, "name")
            if (name in restricted) {
                assertEquals(
                    "Offline manifest must strip $name with tools:node=\"remove\"",
                    "remove",
                    element.getAttributeNS(TOOLS_NS, "node")
                )
                removed.add(name)
            }
        }
        assertEquals(restricted, removed)
    }

    @Test
    fun buildGradle_disablesDependenciesInfoAndExcludesTelemetryOrAds() {
        val gradleText = resolveExistingFile(
            "build.gradle",
            "app-clock/build.gradle"
        ).readText(Charsets.UTF_8)

        val dependenciesInfoMatch = Regex("""dependenciesInfo\s*\{([^}]*)\}""", setOf(RegexOption.DOT_MATCHES_ALL))
            .find(gradleText)
        assertNotNull("Missing dependenciesInfo block in app-clock/build.gradle", dependenciesInfoMatch)
        val infoBody = dependenciesInfoMatch!!.groupValues[1]
        assertTrue(
            "dependenciesInfo must set includeInApk = false",
            Regex("""includeInApk\s*=?\s*false""").containsMatchIn(infoBody)
        )
        assertTrue(
            "dependenciesInfo must set includeInBundle = false",
            Regex("""includeInBundle\s*=?\s*false""").containsMatchIn(infoBody)
        )

        val depsBlockMatch = Regex("""(?m)^dependencies\s*\{(.*)$""", setOf(RegexOption.DOT_MATCHES_ALL))
            .find(gradleText)
        assertNotNull("Missing dependencies block in app-clock/build.gradle", depsBlockMatch)
        val depsText = depsBlockMatch!!.groupValues[1]
        val bannedTokens = listOf("firebase", "gms", "sentry", "crashlytics", "mixpanel", "amplitude")
        val offenders = bannedTokens.filter { token ->
            Regex("""\b$token\b""", RegexOption.IGNORE_CASE).containsMatchIn(depsText)
        }
        assertTrue(
            "Found banned analytics/telemetry/ads dependencies: $offenders",
            offenders.isEmpty()
        )
    }

    @Test
    fun updaterAndHelpGuideCompliance_referencesExpectedContracts() {
        val navText = resolveExistingFile(
            "src/main/java/team/pharos/clock/ui/PharosClockNav.kt",
            "app-clock/src/main/java/team/pharos/clock/ui/PharosClockNav.kt"
        ).readText(Charsets.UTF_8)

        assertTrue(
            "PharosClockNav.kt must reference \"PharosClock\" repository name",
            navText.contains("\"PharosClock\"")
        )
        assertTrue(
            "PharosClockNav.kt must reference GitHubReleaseUpdateChecker",
            navText.contains("GitHubReleaseUpdateChecker")
        )
        assertTrue(
            "PharosClockNav.kt must reference PersistentNetworkAudit",
            navText.contains("PersistentNetworkAudit")
        )

        val helpGuideFile = resolveExistingFile(
            "src/main/java/team/pharos/clock/ui/ClockHelpGuideScreen.kt",
            "app-clock/src/main/java/team/pharos/clock/ui/ClockHelpGuideScreen.kt"
        )
        assertTrue("ClockHelpGuideScreen.kt must be non-empty", helpGuideFile.length() > 0L)
    }

    @Test
    fun databaseSchemaCompliance_declaresVersion2MigrationAndTables() {
        val dbText = resolveExistingFile(
            "src/main/java/team/pharos/clock/data/PharosClockDatabase.kt",
            "app-clock/src/main/java/team/pharos/clock/data/PharosClockDatabase.kt"
        ).readText(Charsets.UTF_8)

        assertTrue("PharosClockDatabase.kt must declare version = 2", dbText.contains("version = 2"))
        assertTrue("PharosClockDatabase.kt must declare MIGRATION_1_2", dbText.contains("MIGRATION_1_2"))
        assertTrue("PharosClockDatabase.kt must reference active_timers", dbText.contains("active_timers"))
        assertTrue("PharosClockDatabase.kt must reference stopwatch_state", dbText.contains("stopwatch_state"))
        assertTrue("PharosClockDatabase.kt must declare unique = true", dbText.contains("unique = true"))
    }

    @Test
    fun mainSources_containZeroAiMentions() {
        val mainDir = resolveExistingFile("src/main", "app-clock/src/main")
        val textExtensions = setOf("kt", "java", "xml", "pro", "md", "txt", "json", "gradle")
        val forbiddenTerms = listOf("cl" + "aude", "anth" + "ropic", "chat" + "gpt", "open" + "ai", "cop" + "ilot")
        val forbidden = Regex("\\b(${forbiddenTerms.joinToString("|")})\\b", RegexOption.IGNORE_CASE)

        val offenders = mainDir.walkTopDown()
            .filter { it.isFile && it.extension.lowercase() in textExtensions }
            .filter { file -> forbidden.containsMatchIn(file.readText(Charsets.UTF_8)) }
            .map { it.relativeTo(mainDir).path }
            .toList()

        assertTrue(
            "Found disallowed AI mentions in app-clock/src/main: $offenders",
            offenders.isEmpty()
        )
    }

    @Test
    fun localization_enAndRuStringsAndPluralsHaveKeyParity() {
        val enStrings = extractNamedKeys(
            resolveExistingFile("src/main/res/values/strings.xml", "app-clock/src/main/res/values/strings.xml"),
            tagName = "string"
        )
        val ruStrings = extractNamedKeys(
            resolveExistingFile("src/main/res/values-ru/strings.xml", "app-clock/src/main/res/values-ru/strings.xml"),
            tagName = "string"
        )
        val missingStringsInRu = enStrings - ruStrings
        val extraStringsInRu = ruStrings - enStrings
        assertTrue(
            "strings.xml key mismatch — missingInRu=$missingStringsInRu, extraInRu=$extraStringsInRu",
            missingStringsInRu.isEmpty() && extraStringsInRu.isEmpty()
        )

        val enPlurals = extractNamedKeys(
            resolveExistingFile("src/main/res/values/plurals.xml", "app-clock/src/main/res/values/plurals.xml"),
            tagName = "plurals"
        )
        val ruPlurals = extractNamedKeys(
            resolveExistingFile("src/main/res/values-ru/plurals.xml", "app-clock/src/main/res/values-ru/plurals.xml"),
            tagName = "plurals"
        )
        val missingPluralsInRu = enPlurals - ruPlurals
        val extraPluralsInRu = ruPlurals - enPlurals
        assertTrue(
            "plurals.xml key mismatch — missingInRu=$missingPluralsInRu, extraInRu=$extraPluralsInRu",
            missingPluralsInRu.isEmpty() && extraPluralsInRu.isEmpty()
        )
    }

    @Test
    fun localization_userFacingStringsContainNoForbiddenJargon() {
        val forbiddenPatterns = listOf(
            "E2EE" to Regex("""\bE2EE\b""", RegexOption.IGNORE_CASE),
            "PBKDF2" to Regex("""\bPBKDF2\b""", RegexOption.IGNORE_CASE),
            "AES-256-GCM" to Regex("""AES-256-GCM""", RegexOption.IGNORE_CASE),
            "в этой сборке" to Regex("""в этой сборке""", RegexOption.IGNORE_CASE),
            "объектов:" to Regex("""объектов:""", RegexOption.IGNORE_CASE)
        )
        val files = listOf(
            resolveExistingFile("src/main/res/values/strings.xml", "app-clock/src/main/res/values/strings.xml"),
            resolveExistingFile("src/main/res/values-ru/strings.xml", "app-clock/src/main/res/values-ru/strings.xml")
        )

        val offenders = mutableListOf<String>()
        for (file in files) {
            val entries = extractStringEntries(file)
            for ((key, value) in entries) {
                for ((label, pattern) in forbiddenPatterns) {
                    if (pattern.containsMatchIn(value)) {
                        offenders.add("${file.parentFile?.name}/${file.name}:$key contains '$label' ($value)")
                    }
                }
            }
        }

        assertTrue(
            "Found forbidden technical jargon in user-facing strings.xml values: $offenders",
            offenders.isEmpty()
        )
    }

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

    private fun collectReceiverIntentActions(document: Document): Set<String> {
        val actions = mutableSetOf<String>()
        val receivers = document.getElementsByTagName("receiver")
        for (i in 0 until receivers.length) {
            val receiver = receivers.item(i) as? Element ?: continue
            val filters = receiver.getElementsByTagName("intent-filter")
            for (j in 0 until filters.length) {
                val filter = filters.item(j) as? Element ?: continue
                val actionNodes = filter.getElementsByTagName("action")
                for (k in 0 until actionNodes.length) {
                    val action = actionNodes.item(k) as? Element ?: continue
                    val name = action.getAttributeNS(ANDROID_NS, "name")
                    if (name.isNotBlank()) actions.add(name)
                }
            }
        }
        return actions
    }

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

    private fun extractNamedKeys(xmlFile: File, tagName: String): Set<String> {
        val document = parseXml(xmlFile)
        val nodes = document.getElementsByTagName(tagName)
        val keys = linkedSetOf<String>()
        for (i in 0 until nodes.length) {
            val element = nodes.item(i) as? Element ?: continue
            val name = element.getAttribute("name")
            if (name.isNotBlank()) keys.add(name)
        }
        return keys
    }

    private fun extractStringEntries(xmlFile: File): List<Pair<String, String>> {
        val document = parseXml(xmlFile)
        val nodes = document.getElementsByTagName("string")
        val entries = mutableListOf<Pair<String, String>>()
        for (i in 0 until nodes.length) {
            val element = nodes.item(i) as? Element ?: continue
            val name = element.getAttribute("name")
            if (name.isNotBlank()) {
                entries.add(name to element.textContent.orEmpty())
            }
        }
        return entries
    }

    private fun resolveExistingFile(vararg candidates: String): File =
        candidates.map(::File).firstOrNull(File::exists)
            ?: error("None of the expected paths exist: ${candidates.joinToString()}")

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
    }
}
