package team.pharos.contacts

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import team.pharos.common.SupportLinks

class ManifestAndFossComplianceTest {
    @Test
    fun manifestHasNoNetworkPermissions() {
        val manifest = resolveExistingFile(
            "src/main/AndroidManifest.xml",
            "app-contacts/src/main/AndroidManifest.xml"
        ).readText()
        assertFalse(manifest.contains("android.permission.INTERNET"))
        assertFalse(manifest.contains("android.permission.ACCESS_NETWORK_STATE"))
    }

    @Test
    fun mainActivityUsesSingleTopLaunchMode() {
        val manifestFile = resolveExistingFile(
            "src/main/AndroidManifest.xml",
            "app-contacts/src/main/AndroidManifest.xml"
        )
        val document = parseXml(manifestFile)
        val activities = document.getElementsByTagName("activity")
        var mainActivity: Element? = null
        for (i in 0 until activities.length) {
            val element = activities.item(i) as? Element ?: continue
            val name = element.getAttributeNS(ANDROID_NS, "name")
            if (name == ".MainActivity" || name.endsWith(".MainActivity")) {
                mainActivity = element
                break
            }
        }
        assertNotNull("MainActivity declaration missing in AndroidManifest.xml", mainActivity)
        assertEquals(
            "singleTop",
            mainActivity?.getAttributeNS(ANDROID_NS, "launchMode")
        )
    }

    @Test
    fun offlineManifestRemovesNetworkPermissionsAndGrantsNone() {
        val offlineManifest = resolveExistingFile(
            "src/offline/AndroidManifest.xml",
            "app-contacts/src/offline/AndroidManifest.xml"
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
                val nodeAction = element.getAttributeNS(TOOLS_NS, "node")
                assertEquals(
                    "Offline manifest must not grant $name without tools:node=\"remove\"",
                    "remove",
                    nodeAction
                )
                removed.add(name)
            }
        }
        assertEquals(restricted, removed)
    }

    @Test
    fun mainSourcesContainNoOAuthMissingLabelMarker() {
        val mainDir = resolveExistingFile("src/main", "app-contacts/src/main")
        val offenders = mainDir.walkTopDown()
            .filter { it.isFile }
            .filter { it.readText(Charsets.UTF_8).contains("OAUTH_MISSING_LABEL") }
            .map { it.relativeTo(mainDir).path }
            .toList()
        assertTrue(
            "Found OAUTH_MISSING_LABEL in app-contacts/src/main: $offenders",
            offenders.isEmpty()
        )
    }

    @Test
    fun supportUrlIsStable() {
        assertEquals("https://app.lava.top/pharosteam", SupportLinks.DONATION_URL)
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
