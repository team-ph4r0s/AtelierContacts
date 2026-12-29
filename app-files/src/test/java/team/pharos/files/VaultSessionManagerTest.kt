package team.pharos.files

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.w3c.dom.Document
import org.w3c.dom.Element
import team.pharos.crypto.DirectoryVaultKeyHandle
import team.pharos.crypto.KeystoreKeyManager
import team.pharos.crypto.VaultCipherSuite
import team.pharos.files.vault.VaultSessionManager

class VaultSessionManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Before
    fun setUp() {
        VaultSessionManager.resetForTest()
    }

    @After
    fun tearDown() {
        VaultSessionManager.resetForTest()
    }

    @Test
    fun isSessionExpired_manualAutoLockZeroNeverExpires() {
        val lastActivity = 1_700_000_000_000L
        assertFalse(VaultSessionManager.isSessionExpired(lastActivity, autoLockMinutes = 0, nowMillis = lastActivity))
        assertFalse(
            VaultSessionManager.isSessionExpired(
                lastActivity,
                autoLockMinutes = 0,
                nowMillis = lastActivity + 24L * 60L * 60_000L
            )
        )
        assertFalse(
            VaultSessionManager.isSessionExpired(
                lastActivity,
                autoLockMinutes = 0,
                nowMillis = Long.MAX_VALUE
            )
        )
        assertFalse(
            VaultSessionManager.isSessionExpired(
                lastActivity,
                autoLockMinutes = -5,
                nowMillis = lastActivity + 60_000L
            )
        )
    }

    @Test
    fun isSessionExpired_enforcesExactTimeoutBoundary() {
        val lastActivity = 5_000_000L
        val timeoutsMinutes = listOf(1, 5, 15, 30)

        for (minutes in timeoutsMinutes) {
            val timeoutMillis = minutes.toLong() * 60_000L
            assertFalse(
                "Session should stay active at t=lastActivity for $minutes min",
                VaultSessionManager.isSessionExpired(lastActivity, minutes, lastActivity)
            )
            assertFalse(
                "Session should stay active 1ms before timeout for $minutes min",
                VaultSessionManager.isSessionExpired(lastActivity, minutes, lastActivity + timeoutMillis - 1L)
            )
            assertTrue(
                "Session must expire at exact timeout boundary for $minutes min",
                VaultSessionManager.isSessionExpired(lastActivity, minutes, lastActivity + timeoutMillis)
            )
            assertTrue(
                "Session must remain expired past timeout for $minutes min",
                VaultSessionManager.isSessionExpired(lastActivity, minutes, lastActivity + timeoutMillis + 1L)
            )
        }
    }

    @Test
    fun isSessionExpired_handlesNegativeDeltaClockSkewAndOverflowSafely() {
        val lastActivity = 1_700_000_000_000L
        assertFalse(
            "Backward clock skew of 1ms must not falsely expire session",
            VaultSessionManager.isSessionExpired(lastActivity, autoLockMinutes = 1, nowMillis = lastActivity - 1L)
        )
        assertFalse(
            "Large backward clock skew must not falsely expire session",
            VaultSessionManager.isSessionExpired(
                lastActivity,
                autoLockMinutes = 5,
                nowMillis = lastActivity - 10L * 60_000L
            )
        )
        assertFalse(
            "Zero timestamp with positive lastActivity must not expire",
            VaultSessionManager.isSessionExpired(lastActivity, autoLockMinutes = 1, nowMillis = 0L)
        )
        assertFalse(
            "Overflowing lastActivity + timeout must not wrap around and falsely expire",
            VaultSessionManager.isSessionExpired(
                lastActivityMillis = Long.MAX_VALUE - 1_000L,
                autoLockMinutes = 5,
                nowMillis = Long.MAX_VALUE
            )
        )
    }

    @Test
    fun directoryVaultKeyHandle_defensivelyCopiesAndWipesKeyMaterial() {
        val rawBytes = ByteArray(DirectoryVaultKeyHandle.MASTER_KEY_BYTES) { idx -> (idx + 17).toByte() }
        val expectedContentKey = rawBytes.copyOfRange(0, DirectoryVaultKeyHandle.SUBKEY_BYTES)
        val expectedNameKey = rawBytes.copyOfRange(
            DirectoryVaultKeyHandle.SUBKEY_BYTES,
            DirectoryVaultKeyHandle.MASTER_KEY_BYTES
        )
        val expectedMasterKey = rawBytes.copyOf()

        val handle = DirectoryVaultKeyHandle(
            masterKeyBytes = rawBytes,
            vaultId = "vault-wipe-test",
            cipherSuite = VaultCipherSuite.CASCADE_AES_KUZNYECHIK
        )
        // Mutating caller's input buffer must not corrupt the handle's internal key copy.
        rawBytes.fill(0)

        assertFalse(handle.isWiped)
        val contentCopy = handle.contentKeyCopy()
        val nameCopy = handle.nameKeyCopy()
        val masterCopy = handle.rawMasterKeyCopy()
        assertArrayEquals(expectedContentKey, contentCopy)
        assertArrayEquals(expectedNameKey, nameCopy)
        assertArrayEquals(expectedMasterKey, masterCopy)

        // Mutating returned defensive copies must not mutate internal key state.
        contentCopy.fill(0)
        nameCopy.fill(0)
        masterCopy.fill(0)
        assertArrayEquals(expectedContentKey, handle.contentKeyCopy())
        assertArrayEquals(expectedNameKey, handle.nameKeyCopy())

        handle.wipe()
        assertTrue("Handle must report isWiped after wipe()", handle.isWiped)
        // Idempotent second wipe must not throw.
        handle.wipe()
        assertTrue(handle.isWiped)

        assertThrowsIllegalState("contentKeyCopy after wipe") { handle.contentKeyCopy() }
        assertThrowsIllegalState("nameKeyCopy after wipe") { handle.nameKeyCopy() }
        assertThrowsIllegalState("rawMasterKeyCopy after wipe") { handle.rawMasterKeyCopy() }

        // Closeable.close() must also wipe the handle.
        val closeableHandle = createKeyHandle("vault-close-test", VaultCipherSuite.KUZNYECHIK_256)
        closeableHandle.use { active ->
            assertFalse(active.isWiped)
        }
        assertTrue("Handle must be wiped after close()", closeableHandle.isWiped)
        assertThrowsIllegalState("rawMasterKeyCopy after close") { closeableHandle.rawMasterKeyCopy() }
    }

    @Test
    fun lockVault_wipesTargetHandleAndPreservesOtherActiveSessions() {
        var fakeNow = 10_000_000L
        VaultSessionManager.nowMillisProvider = { fakeNow }

        val dirA = tempFolder.newFolder("vault_a")
        val dirB = tempFolder.newFolder("vault_b")
        val handleA = createKeyHandle("vault-a", VaultCipherSuite.AES_256_GCM)
        val handleB = createKeyHandle("vault-b", VaultCipherSuite.KUZNYECHIK_256)

        VaultSessionManager.registerActiveSessionForTest("vault-a", handleA, dirA, autoLockMinutes = 5)
        VaultSessionManager.registerActiveSessionForTest("vault-b", handleB, dirB, autoLockMinutes = 5)

        assertEquals(setOf("vault-a", "vault-b"), VaultSessionManager.unlockedVaultIds.value)
        assertTrue(VaultSessionManager.isUnlocked("vault-a"))
        assertTrue(VaultSessionManager.isUnlocked("vault-b"))
        assertSame(handleA, VaultSessionManager.getActiveHandle("vault-a"))
        assertSame(handleB, VaultSessionManager.getActiveHandle("vault-b"))

        val changesBeforeLock = VaultSessionManager.sessionChanges.value
        VaultSessionManager.lockVault(vaultId = "vault-a")

        assertTrue("Locked vault handle must be wiped", handleA.isWiped)
        assertFalse("Other active vault handle must remain intact", handleB.isWiped)
        assertFalse(VaultSessionManager.isUnlocked("vault-a"))
        assertNull(VaultSessionManager.getActiveHandle("vault-a"))
        assertTrue(VaultSessionManager.isUnlocked("vault-b"))
        assertSame(handleB, VaultSessionManager.getActiveHandle("vault-b"))
        assertEquals(setOf("vault-b"), VaultSessionManager.unlockedVaultIds.value)
        assertTrue(
            "sessionChanges must advance after lockVault",
            VaultSessionManager.sessionChanges.value > changesBeforeLock
        )

        // Repeated or blank lockVault calls are safe no-ops.
        VaultSessionManager.lockVault(vaultId = "vault-a")
        VaultSessionManager.lockVault(vaultId = "   ")
        assertEquals(setOf("vault-b"), VaultSessionManager.unlockedVaultIds.value)
    }

    @Test
    fun lockAll_wipesEveryHandleAndClearsAllSessions() {
        val fakeNow = 20_000_000L
        VaultSessionManager.nowMillisProvider = { fakeNow }

        val handles = listOf(
            "vault-1" to createKeyHandle("vault-1", VaultCipherSuite.AES_256_GCM),
            "vault-2" to createKeyHandle("vault-2", VaultCipherSuite.KUZNYECHIK_256),
            "vault-3" to createKeyHandle("vault-3", VaultCipherSuite.CASCADE_AES_KUZNYECHIK)
        )
        for ((id, handle) in handles) {
            VaultSessionManager.registerActiveSessionForTest(
                vaultId = id,
                handle = handle,
                vaultDir = tempFolder.newFolder("dir_$id"),
                autoLockMinutes = 0
            )
        }
        assertEquals(setOf("vault-1", "vault-2", "vault-3"), VaultSessionManager.unlockedVaultIds.value)

        val changesBefore = VaultSessionManager.sessionChanges.value
        VaultSessionManager.lockAll()

        assertTrue("unlockedVaultIds must be empty after lockAll", VaultSessionManager.unlockedVaultIds.value.isEmpty())
        assertTrue(
            "sessionChanges must advance after lockAll",
            VaultSessionManager.sessionChanges.value > changesBefore
        )
        for ((id, handle) in handles) {
            assertTrue("Handle for $id must be wiped after lockAll", handle.isWiped)
            assertFalse("Vault $id must report locked after lockAll", VaultSessionManager.isUnlocked(id))
            assertNull("getActiveHandle($id) must return null after lockAll", VaultSessionManager.getActiveHandle(id))
            assertThrowsIllegalState("wiped handle $id") { handle.rawMasterKeyCopy() }
        }
    }

    @Test
    fun activeSession_touchExtendsTimeoutAndExpiryAutoWipesHandle() {
        var fakeNow = 50_000_000L
        VaultSessionManager.nowMillisProvider = { fakeNow }

        val timedHandle = createKeyHandle("vault-timed", VaultCipherSuite.AES_256_GCM)
        val manualHandle = createKeyHandle("vault-manual", VaultCipherSuite.KUZNYECHIK_256)
        VaultSessionManager.registerActiveSessionForTest(
            vaultId = "vault-timed",
            handle = timedHandle,
            vaultDir = tempFolder.newFolder("dir_timed"),
            autoLockMinutes = 5,
            lastActivityMillis = fakeNow
        )
        VaultSessionManager.registerActiveSessionForTest(
            vaultId = "vault-manual",
            handle = manualHandle,
            vaultDir = tempFolder.newFolder("dir_manual"),
            autoLockMinutes = 0,
            lastActivityMillis = fakeNow
        )

        // Advance 4 minutes (< 5m) and touch to reset idle timer.
        fakeNow += 4L * 60_000L
        assertTrue(VaultSessionManager.isUnlocked("vault-timed"))
        VaultSessionManager.touch("vault-timed")

        // Advance another 4 minutes (8m from unlock, 4m from touch) -> still active.
        fakeNow += 4L * 60_000L
        assertSame(timedHandle, VaultSessionManager.getActiveHandle("vault-timed"))
        assertFalse(timedHandle.isWiped)

        // Advance full 5 minutes from last getActiveHandle -> expires and wipes automatically.
        fakeNow += 5L * 60_000L
        assertEquals(1, VaultSessionManager.sweepExpiredSessions())
        assertTrue("Expired handle must be wiped", timedHandle.isWiped)
        assertNull(VaultSessionManager.getActiveHandle("vault-timed"))
        assertFalse(VaultSessionManager.isUnlocked("vault-timed"))

        // Manual autoLockMinutes == 0 vault stays unlocked and intact.
        assertFalse(manualHandle.isWiped)
        assertTrue(VaultSessionManager.isUnlocked("vault-manual"))
        assertEquals(setOf("vault-manual"), VaultSessionManager.unlockedVaultIds.value)
    }

    @Test
    fun biometricBlobCodecAndSafeExtension_validateStructureAndSanitize() {
        val iv = ByteArray(KeystoreKeyManager.GCM_IV_BYTES) { (it + 1).toByte() }
        val ciphertext = ByteArray(DirectoryVaultKeyHandle.MASTER_KEY_BYTES + 16) { (it * 3 + 5).toByte() }

        val blob = VaultSessionManager.encodeBiometricBlob(iv, ciphertext)
        val decoded = VaultSessionManager.decodeBiometricBlob(blob)
        assertNotNull("Valid biometric blob must decode", decoded)
        assertArrayEquals(iv, decoded!!.first)
        assertArrayEquals(ciphertext, decoded.second)

        val badVersion = blob.copyOf().also { it[0] = 0x02 }
        assertNull("Unsupported blob version must be rejected", VaultSessionManager.decodeBiometricBlob(badVersion))

        val badIvLen = blob.copyOf().also { it[1] = 8 }
        assertNull("Unexpected IV length header must be rejected", VaultSessionManager.decodeBiometricBlob(badIvLen))

        assertNull(
            "Truncated biometric blob must be rejected",
            VaultSessionManager.decodeBiometricBlob(blob.copyOf(blob.size - 1))
        )

        assertEquals("pdf", VaultSessionManager.extractSafeExtension("Report.PDF"))
        assertEquals("bin", VaultSessionManager.extractSafeExtension("no_extension"))
        assertEquals("bin", VaultSessionManager.extractSafeExtension(".hidden"))
        assertEquals("bin", VaultSessionManager.extractSafeExtension("bad.e/x"))
        assertEquals("bin", VaultSessionManager.extractSafeExtension("file.extensiontoolong123"))
    }

    @Test
    fun mainManifest_declaresBiometricPermissionsAndPreservesSecurityHardening() {
        val manifestFile = resolveExistingFile(
            "src/main/AndroidManifest.xml",
            "app-files/src/main/AndroidManifest.xml"
        )
        val document = parseXml(manifestFile)

        val permissions = document.getElementsByTagName("uses-permission")
        var hasUseBiometric = false
        var fingerprintMaxSdk: String? = null
        var hasInternet = false

        for (i in 0 until permissions.length) {
            val element = permissions.item(i) as? Element ?: continue
            val name = element.getAttributeNS(ANDROID_NS, "name")
            when (name) {
                "android.permission.USE_BIOMETRIC" -> hasUseBiometric = true
                "android.permission.USE_FINGERPRINT" -> {
                    fingerprintMaxSdk = element.getAttributeNS(ANDROID_NS, "maxSdkVersion")
                }
                "android.permission.INTERNET" -> hasInternet = true
            }
        }

        assertTrue("app-files main manifest must declare android.permission.USE_BIOMETRIC", hasUseBiometric)
        assertEquals(
            "app-files main manifest must declare android.permission.USE_FINGERPRINT with android:maxSdkVersion=\"28\"",
            "28",
            fingerprintMaxSdk
        )
        assertFalse("app-files src/main manifest must never declare android.permission.INTERNET", hasInternet)

        val applications = document.getElementsByTagName("application")
        assertTrue("Missing <application> element in AndroidManifest.xml", applications.length > 0)
        val application = applications.item(0) as Element
        assertEquals(
            "application must set android:allowBackup=\"false\"",
            "false",
            application.getAttributeNS(ANDROID_NS, "allowBackup")
        )
        assertEquals(
            "application must set android:usesCleartextTraffic=\"false\"",
            "false",
            application.getAttributeNS(ANDROID_NS, "usesCleartextTraffic")
        )
    }

    @Test
    fun vaultUiScreens_omitFakePasswordOnlyPillAndBannedCryptoJargon() {
        val vaultArchivesFile = resolveExistingFile(
            "src/main/java/team/pharos/files/ui/VaultArchivesScreen.kt",
            "app-files/src/main/java/team/pharos/files/ui/VaultArchivesScreen.kt"
        )
        val vaultArchivesSource = vaultArchivesFile.readText(Charsets.UTF_8)
        assertFalse(
            "VaultArchivesScreen.kt must no longer contain the static fake pill 'Только по паролю'",
            vaultArchivesSource.contains("Только по паролю", ignoreCase = true)
        )

        val liveBrowserFile = resolveExistingFile(
            "src/main/java/team/pharos/files/ui/LiveVaultBrowserScreen.kt",
            "app-files/src/main/java/team/pharos/files/ui/LiveVaultBrowserScreen.kt"
        )
        val liveBrowserSource = liveBrowserFile.readText(Charsets.UTF_8)
        val bannedJargon = listOf("PHRK02", "AEAD", "EtM", "SIV", "HKDF")
        val offenders = bannedJargon.filter { token ->
            Regex("""\b${Regex.escape(token)}\b""", RegexOption.IGNORE_CASE).containsMatchIn(liveBrowserSource)
        }
        assertTrue(
            "LiveVaultBrowserScreen.kt must not contain banned technical jargon: $offenders",
            offenders.isEmpty()
        )
    }

    private fun createKeyHandle(vaultId: String, suite: VaultCipherSuite): DirectoryVaultKeyHandle {
        val keyMaterial = ByteArray(DirectoryVaultKeyHandle.MASTER_KEY_BYTES) { idx ->
            ((idx * 29 + vaultId.hashCode()) and 0xFF).toByte()
        }
        return DirectoryVaultKeyHandle(
            masterKeyBytes = keyMaterial,
            vaultId = vaultId,
            cipherSuite = suite
        )
    }

    private fun assertThrowsIllegalState(label: String, block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalStateException for $label")
        } catch (_: IllegalStateException) {
            // Expected after handle wipe.
        }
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
    }
}
