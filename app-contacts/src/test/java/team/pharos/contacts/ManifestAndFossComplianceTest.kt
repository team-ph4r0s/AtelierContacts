package team.pharos.contacts

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import team.pharos.common.SupportLinks

class ManifestAndFossComplianceTest {
    @Test
    fun manifestHasNoNetworkPermissions() {
        val candidates = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app-contacts/src/main/AndroidManifest.xml")
        )
        val manifest = candidates.firstOrNull(File::exists)?.readText() ?: error("manifest not found")
        assertFalse(manifest.contains("android.permission.INTERNET"))
        assertFalse(manifest.contains("android.permission.ACCESS_NETWORK_STATE"))
    }

    @Test
    fun supportUrlIsStable() {
        assertEquals("https://app.lava.top/pharosteam", SupportLinks.DONATION_URL)
    }
}
