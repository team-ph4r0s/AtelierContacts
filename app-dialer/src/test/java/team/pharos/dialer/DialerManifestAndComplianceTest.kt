package team.pharos.dialer

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element

class DialerManifestAndComplianceTest {

    @Test
    fun mainManifest_disablesBackupUsesSingleTopQueriesShizukuAndOmitsForbiddenPermissions() {
        val manifestFile = resolveExistingFile(
            "src/main/AndroidManifest.xml",
            "app-dialer/src/main/AndroidManifest.xml"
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

        val mainActivity = findActivity(document, ".MainActivity")
        assertNotNull("MainActivity declaration missing in AndroidManifest.xml", mainActivity)
        assertEquals(
            "singleTop",
            mainActivity?.getAttributeNS(ANDROID_NS, "launchMode")
        )

        val queriedPackages = collectQueriedPackages(document)
        assertTrue(
            "<queries> must declare $SHIZUKU_PACKAGE",
            SHIZUKU_PACKAGE in queriedPackages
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
            "app-dialer/src/offline/AndroidManifest.xml"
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
            "app-dialer/build.gradle"
        ).readText(Charsets.UTF_8)

        val dependenciesInfoMatch = Regex("""dependenciesInfo\s*\{([^}]*)\}""", setOf(RegexOption.DOT_MATCHES_ALL))
            .find(gradleText)
        assertNotNull("Missing dependenciesInfo block in app-dialer/build.gradle", dependenciesInfoMatch)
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
        assertNotNull("Missing dependencies block in app-dialer/build.gradle", depsBlockMatch)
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
            "src/main/java/team/pharos/dialer/ui/PharosDialerNav.kt",
            "app-dialer/src/main/java/team/pharos/dialer/ui/PharosDialerNav.kt"
        ).readText(Charsets.UTF_8)

        assertTrue(
            "PharosDialerNav.kt must reference \"PharosDialer\" repository name",
            navText.contains("\"PharosDialer\"")
        )
        assertTrue(
            "PharosDialerNav.kt must reference GitHubReleaseUpdateChecker",
            navText.contains("GitHubReleaseUpdateChecker")
        )
        assertTrue(
            "PharosDialerNav.kt must reference PersistentNetworkAudit",
            navText.contains("PersistentNetworkAudit")
        )

        val helpGuideFile = resolveExistingFile(
            "src/main/java/team/pharos/dialer/ui/DialerHelpGuideScreen.kt",
            "app-dialer/src/main/java/team/pharos/dialer/ui/DialerHelpGuideScreen.kt"
        )
        assertTrue("DialerHelpGuideScreen.kt must be non-empty", helpGuideFile.length() > 0L)
    }

    @Test
    fun mainSources_containZeroAiMentions() {
        val mainDir = resolveExistingFile("src/main", "app-dialer/src/main")
        val textExtensions = setOf("kt", "java", "xml", "pro", "md", "txt", "json", "gradle")
        val forbiddenTerms = listOf("cl" + "aude", "anth" + "ropic", "chat" + "gpt", "open" + "ai", "cop" + "ilot")
        val forbidden = Regex("\\b(${forbiddenTerms.joinToString("|")})\\b", RegexOption.IGNORE_CASE)

        val offenders = mainDir.walkTopDown()
            .filter { it.isFile && it.extension.lowercase() in textExtensions }
            .filter { file -> forbidden.containsMatchIn(file.readText(Charsets.UTF_8)) }
            .map { it.relativeTo(mainDir).path }
            .toList()

        assertTrue(
            "Found disallowed AI mentions in app-dialer/src/main: $offenders",
            offenders.isEmpty()
        )
    }

    @Test
    fun localization_enAndRuStringsAndPluralsHaveKeyParity() {
        val enStrings = extractNamedKeys(
            resolveExistingFile("src/main/res/values/strings.xml", "app-dialer/src/main/res/values/strings.xml"),
            tagName = "string"
        )
        val ruStrings = extractNamedKeys(
            resolveExistingFile("src/main/res/values-ru/strings.xml", "app-dialer/src/main/res/values-ru/strings.xml"),
            tagName = "string"
        )
        val missingStringsInRu = enStrings - ruStrings
        val extraStringsInRu = ruStrings - enStrings
        assertTrue(
            "strings.xml key mismatch — missingInRu=$missingStringsInRu, extraInRu=$extraStringsInRu",
            missingStringsInRu.isEmpty() && extraStringsInRu.isEmpty()
        )

        val enPlurals = extractNamedKeys(
            resolveExistingFile("src/main/res/values/plurals.xml", "app-dialer/src/main/res/values/plurals.xml"),
            tagName = "plurals"
        )
        val ruPlurals = extractNamedKeys(
            resolveExistingFile("src/main/res/values-ru/plurals.xml", "app-dialer/src/main/res/values-ru/plurals.xml"),
            tagName = "plurals"
        )
        val missingPluralsInRu = enPlurals - ruPlurals
        val extraPluralsInRu = ruPlurals - enPlurals
        assertTrue(
            "plurals.xml key mismatch — missingInRu=$missingPluralsInRu, extraInRu=$extraPluralsInRu",
            missingPluralsInRu.isEmpty() && extraPluralsInRu.isEmpty()
        )
    }

    private fun findActivity(document: Document, expectedName: String): Element? {
        val activities = document.getElementsByTagName("activity")
        for (i in 0 until activities.length) {
            val element = activities.item(i) as? Element ?: continue
            val name = element.getAttributeNS(ANDROID_NS, "name")
            if (name == expectedName || name.endsWith(expectedName)) {
                return element
            }
        }
        return null
    }

    private fun collectQueriedPackages(document: Document): Set<String> {
        val result = mutableSetOf<String>()
        val queriesNodes = document.getElementsByTagName("queries")
        for (i in 0 until queriesNodes.length) {
            val queries = queriesNodes.item(i) as? Element ?: continue
            val packages = queries.getElementsByTagName("package")
            for (j in 0 until packages.length) {
                val pkg = packages.item(j) as? Element ?: continue
                val name = pkg.getAttributeNS(ANDROID_NS, "name")
                if (name.isNotBlank()) result.add(name)
            }
        }
        return result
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
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    }
}
