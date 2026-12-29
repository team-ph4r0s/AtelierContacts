package team.pharos.interop

import java.io.File
import java.util.Locale
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element

class SuiteInteropWave30Test {

    // -------------------------------------------------------------------------
    // 1. Notes deep-link contracts: pharos://notes/open?id= & new?mode=
    // -------------------------------------------------------------------------

    @Test
    fun notesDeepLinks_openByIdAndQuickCreateModeContractsHoldAcrossCoreAndAppNotes() {
        val openByIdUris = listOf(
            "pharos://notes/open?id=1",
            "pharos://notes/open?id=42",
            "pharos://notes/open?id=${Long.MAX_VALUE}",
            "pharos-notes://open?id=42",
            "PHAROS://NOTES/OPEN?id=99"
        )
        for (uri in openByIdUris) {
            val parsed = PharosDeepLinkParser.parse(uri)
            assertTrue("Expected OpenNote for '$uri', got $parsed", parsed is PharosDeepLink.OpenNote)
            assertEquals(PharosSuiteApps.NOTES, parsed?.app)
        }

        val quickCreateUris = listOf(
            "pharos://notes/new?mode=note",
            "pharos://notes/new?mode=checklist",
            "pharos-notes://new?mode=note",
            "pharos-notes://new?mode=checklist",
            "pharos://notes/new?mode=checklist&title=Groceries"
        )
        for (uri in quickCreateUris) {
            val parsed = PharosDeepLinkParser.parse(uri)
            assertTrue("Expected CreateNote for '$uri', got $parsed", parsed is PharosDeepLink.CreateNote)
            assertEquals(PharosSuiteApps.NOTES, parsed?.app)
        }

        val hostileNotesUris = listOf(
            "pharos://notes/open?id=42#frag",
            "pharos://notes/open?id=42&id=43",
            "pharos://notes/open?id=42%00",
            "pharos://notes/open?id=42\u202E",
            "pharos://notes/new?mode=note&mode=checklist",
            "pharos://notes/new?mode=checklist#section",
            "pharos://notes/new?mode=%ZZ",
            "pharos://notes/new?mode=checklist&title=${"a".repeat(MAX_URI_LENGTH)}"
        )
        for (uri in hostileNotesUris) {
            assertNull("Expected core parser rejection for '$uri'", PharosDeepLinkParser.parse(uri))
        }

        val notesMainActivity = resolveRepoFile(
            "app-notes/src/main/java/team/pharos/notes/MainActivity.kt"
        ).readText(Charsets.UTF_8)
        assertTrue(
            "app-notes MainActivity must define NUMERIC_ID_UID_PREFIX = \"id:\"",
            notesMainActivity.contains("NUMERIC_ID_UID_PREFIX: String = \"id:\"")
        )
        assertTrue(
            "app-notes MainActivity must define CHECKLIST_DEEP_LINK_BODY = \"- [ ] \"",
            notesMainActivity.contains("CHECKLIST_DEEP_LINK_BODY: String = \"- [ ] \"")
        )
        assertTrue(
            "app-notes MainActivity must strictly validate positive Long ids",
            notesMainActivity.contains("private fun parsePositiveNumericId(") &&
                notesMainActivity.contains("queryParams.containsKey(\"id\")")
        )
        assertTrue(
            "app-notes MainActivity must handle mode=note|checklist and fail closed on unknown mode",
            notesMainActivity.contains("queryParams.containsKey(\"mode\")") &&
                notesMainActivity.contains("DEEP_LINK_MODE_CHECKLIST") &&
                notesMainActivity.contains("DEEP_LINK_MODE_NOTE")
        )

        val notesNav = resolveRepoFile(
            "app-notes/src/main/java/team/pharos/notes/ui/PharosNotesNav.kt"
        ).readText(Charsets.UTF_8)
        assertTrue(
            "PharosNotesNav must resolve numeric id UIDs via parseNumericNoteIdFromUid",
            notesNav.contains("internal fun parseNumericNoteIdFromUid(") &&
                notesNav.contains("parseNumericNoteIdFromUid(targetUid)")
        )

        val widgetUpdater = resolveRepoFile(
            "app-notes/src/main/java/team/pharos/notes/widget/NotesWidgetUpdater.kt"
        ).readText(Charsets.UTF_8)
        assertTrue(
            "NotesWidgetUpdater must build pharos://notes/open?id= with positive id guard",
            widgetUpdater.contains("\"pharos://notes/open?id=\"") &&
                widgetUpdater.contains("require(noteId > 0L)")
        )
        assertTrue(
            "NotesWidgetUpdater must build pharos://notes/new?mode= for note and checklist",
            widgetUpdater.contains("\"pharos://notes/new?mode=\"") &&
                widgetUpdater.contains("QUICK_CREATE_MODE_NOTE") &&
                widgetUpdater.contains("QUICK_CREATE_MODE_CHECKLIST")
        )

        val reminderScheduler = resolveRepoFile(
            "app-notes/src/main/java/team/pharos/notes/reminder/NoteReminderScheduler.kt"
        ).readText(Charsets.UTF_8)
        assertTrue(
            "NoteReminderScheduler must emit pharos://notes/open?id=\$noteId",
            reminderScheduler.contains("\"pharos://notes/open?id=\$noteId\"")
        )
    }

    // -------------------------------------------------------------------------
    // 2. Calendar deep-link contract: pharos://calendar/date?day=...
    // -------------------------------------------------------------------------

    @Test
    fun calendarDateDeepLink_roundTripsAndValidatesAcrossCoreAndAppCalendar() {
        val validEpochDays = listOf(null, -25_567L, -1L, 0L, 20_500L, 47_846L)
        for (epochDay in validEpochDays) {
            val link = PharosDeepLink.OpenCalendarDate(epochDay = epochDay)
            val unified = PharosDeepLinkParser.toUnifiedUri(link)
            val appUri = PharosDeepLinkParser.toAppUri(link)
            if (epochDay == null) {
                assertEquals("pharos://calendar/date", unified)
                assertEquals("pharos-calendar://date", appUri)
            } else {
                assertEquals("pharos://calendar/date?day=$epochDay", unified)
                assertEquals("pharos-calendar://date?day=$epochDay", appUri)
            }
            assertEquals(link, PharosDeepLinkParser.parse(unified))
            assertEquals(link, PharosDeepLinkParser.parse(appUri))
        }

        val invalidDateUris = listOf(
            "pharos://calendar/date?day=abc",
            "pharos://calendar/date?day=12.5",
            "pharos://calendar/date?day=9223372036854775808",
            "pharos://calendar/date?day=-9223372036854775809",
            "pharos://calendar/date?day=20500&day=20501",
            "pharos://calendar/date?day=20500#frag",
            "pharos://calendar/date?day=20500%00",
            "pharos://calendar/date?day=20500\u202E",
            "pharos-calendar://date?day=%2020500%20"
        )
        for (uri in invalidDateUris) {
            assertNull("Expected rejection for '$uri'", PharosDeepLinkParser.parse(uri))
        }

        val calendarMainActivity = resolveRepoFile(
            "app-calendar/src/main/java/team/pharos/calendar/MainActivity.kt"
        ).readText(Charsets.UTF_8)
        assertTrue(
            "app-calendar MainActivity must validate epochDay via LocalDate.ofEpochDay",
            calendarMainActivity.contains("LocalDate.ofEpochDay(epochDay)") &&
                calendarMainActivity.contains("internal fun parseSafeCalendarDeepLink(")
        )
        assertTrue(
            "app-calendar MainActivity must restrict prefixes to pharos://calendar/ and pharos-calendar://",
            calendarMainActivity.contains("\"pharos://calendar/\"") &&
                calendarMainActivity.contains("\"pharos-calendar://\"")
        )

        val calendarWidgetUpdater = resolveRepoFile(
            "app-calendar/src/main/java/team/pharos/calendar/widget/CalendarWidgetUpdater.kt"
        ).readText(Charsets.UTF_8)
        assertTrue(
            "CalendarWidgetUpdater must emit pharos://calendar/date with bounded epochDay",
            calendarWidgetUpdater.contains("\"pharos://calendar/date\"") &&
                calendarWidgetUpdater.contains("CALENDAR_WIDGET_MIN_EPOCH_DAY") &&
                calendarWidgetUpdater.contains("CALENDAR_WIDGET_MAX_EPOCH_DAY")
        )
    }

    // -------------------------------------------------------------------------
    // 3. All 8 app manifests deep-link filters, singleTop & core/interop queries
    // -------------------------------------------------------------------------

    @Test
    fun allEightAppManifests_matchSuiteDeepLinkSchemesSingleTopAndCoreQueries() {
        for (app in PharosSuiteApps.all) {
            val moduleName = "app-${app.id}"
            val manifest = parseXml(resolveRepoFile("$moduleName/src/main/AndroidManifest.xml"))
            val mainActivity = findComponent(manifest, "activity", ".MainActivity")
            assertNotNull("$moduleName missing .MainActivity", mainActivity)
            assertEquals(
                "$moduleName MainActivity must set launchMode=\"singleTop\"",
                "singleTop",
                mainActivity!!.getAttributeNS(ANDROID_NS, "launchMode")
            )

            val viewFilters = childElements(mainActivity, "intent-filter").filter {
                filterHasAction(it, ACTION_VIEW) &&
                    filterHasCategory(it, CATEGORY_DEFAULT) &&
                    filterHasCategory(it, CATEGORY_BROWSABLE)
            }
            val hasUnifiedFilter = viewFilters.any { filter ->
                childElements(filter, "data").any { data ->
                    data.getAttributeNS(ANDROID_NS, "scheme") == UNIFIED_SCHEME &&
                        data.getAttributeNS(ANDROID_NS, "host") == app.id
                }
            }
            val hasAppSchemeFilter = viewFilters.any { filter ->
                childElements(filter, "data").any { data ->
                    data.getAttributeNS(ANDROID_NS, "scheme") == app.deepLinkScheme
                }
            }
            assertTrue("$moduleName missing pharos://${app.id} intent-filter", hasUnifiedFilter)
            assertTrue("$moduleName missing ${app.deepLinkScheme}:// intent-filter", hasAppSchemeFilter)
        }

        val suiteManifest = parseXml(resolveRepoFile("app-suite/src/main/AndroidManifest.xml"))
        val suiteMainActivity = findComponent(suiteManifest, "activity", ".MainActivity")
        assertNotNull("app-suite missing .MainActivity", suiteMainActivity)
        assertEquals(
            "app-suite MainActivity must set launchMode=\"singleTop\"",
            "singleTop",
            suiteMainActivity!!.getAttributeNS(ANDROID_NS, "launchMode")
        )
        val hasSuiteSchemeFilter = childElements(suiteMainActivity, "intent-filter").any { filter ->
            filterHasAction(filter, ACTION_VIEW) &&
                filterHasCategory(filter, CATEGORY_DEFAULT) &&
                filterHasCategory(filter, CATEGORY_BROWSABLE) &&
                childElements(filter, "data").any { data ->
                    data.getAttributeNS(ANDROID_NS, "scheme") == PharosSuiteApps.SUITE.deepLinkScheme
                }
        }
        assertTrue("app-suite missing pharos-suite:// intent-filter", hasSuiteSchemeFilter)

        val interopManifest = parseXml(resolveRepoFile("core/interop/src/main/AndroidManifest.xml"))
        val queriedPackages = collectQueriedPackages(interopManifest)
        val expectedPackages = PharosSuiteApps.allWithHub.map { it.packageId }.toSet() +
            ArcaSafeOpener.ARCA_PACKAGE_ID
        assertEquals(
            "core/interop <queries> must declare all 8 Pharos apps plus Arca",
            expectedPackages,
            queriedPackages
        )

        val smokeLinks = listOf(
            PharosDeepLink.OpenContact(contactLookupOrId = "lookup-1"),
            PharosDeepLink.DialNumber(phone = "+79991234567"),
            PharosDeepLink.OpenSmsThread(phoneOrThreadId = "+79991234567"),
            PharosDeepLink.OpenNote(noteUid = "uid-1", title = "Note"),
            PharosDeepLink.OpenCalendarDate(epochDay = 20_500L),
            PharosDeepLink.OpenClockTab(tab = "timers"),
            PharosDeepLink.OpenFilesPath(relativePath = "Documents/report.pdf"),
            PharosDeepLink.OpenSuiteApp(appId = ArcaSafeOpener.ARCA_APP_ID)
        )
        assertEquals(
            PharosSuiteApps.allWithHub.map { it.id }.toSet(),
            smokeLinks.map { it.app.id }.toSet()
        )
        for (link in smokeLinks) {
            assertEquals(link, PharosDeepLinkParser.parse(PharosDeepLinkParser.toUnifiedUri(link)))
            assertEquals(link, PharosDeepLinkParser.parse(PharosDeepLinkParser.toAppUri(link)))
        }
    }

    // -------------------------------------------------------------------------
    // 4. Arca (org.arca.viewer) pinned cert SHA-256 integrity
    // -------------------------------------------------------------------------

    @Test
    fun arcaPinnedCertificateSha256_intactConsistentAcrossInteropAndSuiteCatalog() {
        assertEquals(EXPECTED_ARCA_PACKAGE_ID, ArcaSafeOpener.ARCA_PACKAGE_ID)
        assertEquals(EXPECTED_ARCA_CERT_SHA256_FORMATTED, ArcaSafeOpener.ARCA_OFFICIAL_CERT_SHA256_FORMATTED)
        assertEquals(EXPECTED_ARCA_CERT_SHA256_LOWER, ArcaSafeOpener.ARCA_OFFICIAL_CERT_SHA256)
        assertEquals(
            EXPECTED_ARCA_CERT_SHA256_LOWER,
            EXPECTED_ARCA_CERT_SHA256_FORMATTED.replace(":", "").lowercase(Locale.ROOT)
        )
        assertEquals("pharos-suite://app/arca", ArcaSafeOpener.SUITE_APP_DEEP_LINK_ARCA)
        assertEquals(
            PharosDeepLink.OpenSuiteApp(appId = "arca"),
            PharosDeepLinkParser.parse(ArcaSafeOpener.SUITE_APP_DEEP_LINK_ARCA)
        )

        val digestBytes = ArcaSafeOpener.decodeHexBytes(ArcaSafeOpener.ARCA_OFFICIAL_CERT_SHA256)
        assertEquals(32, digestBytes.size)
        assertTrue(ArcaSafeOpener.verifyOfficialArcaSigner(listOf(digestBytes)))
        assertFalse(ArcaSafeOpener.verifyOfficialArcaSigner(emptyList()))
        assertFalse(ArcaSafeOpener.verifyOfficialArcaSigner(listOf(digestBytes, digestBytes.copyOf())))
        val flipped = digestBytes.copyOf().also { it[31] = (it[31].toInt() xor 0x01).toByte() }
        assertFalse(ArcaSafeOpener.verifyOfficialArcaSigner(listOf(flipped)))
        assertFalse(ArcaSafeOpener.verifyOfficialArcaSigner(listOf(digestBytes.copyOf(31))))

        assertTrue(
            ArcaSafeOpener.isValidArcaContentUri(
                scheme = "content",
                authority = "team.pharos.files.fileprovider",
                rawUri = "content://team.pharos.files.fileprovider/shared/doc.pdf"
            )
        )
        assertFalse(
            ArcaSafeOpener.isValidArcaContentUri(
                scheme = "file",
                authority = "team.pharos.files.fileprovider",
                rawUri = "file:///sdcard/doc.pdf"
            )
        )
        assertFalse(
            ArcaSafeOpener.isValidArcaContentUri(
                scheme = "content",
                authority = "team.pharos.files.fileprovider",
                rawUri = "content://team.pharos.files.fileprovider/shared/doc.pdf#frag"
            )
        )

        val openerSrc = resolveRepoFile(
            "core/interop/src/main/java/team/pharos/interop/ArcaSafeOpener.kt"
        ).readText(Charsets.UTF_8)
        assertFalse(
            "ArcaSafeOpener must never invoke Intent.createChooser",
            openerSrc.contains("Intent.createChooser(")
        )

        val suiteCatalogSrc = resolveRepoFile(
            "app-suite/src/main/java/team/pharos/suite/catalog/SuiteCatalog.kt"
        ).readText(Charsets.UTF_8)
        assertTrue(
            "SuiteCatalog must pin exact Arca lowercase SHA-256",
            suiteCatalogSrc.contains("\"$EXPECTED_ARCA_CERT_SHA256_LOWER\"")
        )
        assertTrue(
            "SuiteCatalog must pin exact Arca formatted SHA-256",
            suiteCatalogSrc.contains("\"$EXPECTED_ARCA_CERT_SHA256_FORMATTED\"")
        )
        assertTrue(
            "SuiteCatalog must pin exact Arca package ID",
            suiteCatalogSrc.contains("const val ARCA_PACKAGE_ID = \"$EXPECTED_ARCA_PACKAGE_ID\"")
        )

        val arcaQueryModules = listOf("core/interop", "app-suite", "app-files", "app-notes", "app-messages")
        for (mod in arcaQueryModules) {
            val queries = collectQueriedPackages(parseXml(resolveRepoFile("$mod/src/main/AndroidManifest.xml")))
            assertTrue(
                "$mod/src/main/AndroidManifest.xml must declare <package android:name=\"$EXPECTED_ARCA_PACKAGE_ID\" /> in <queries>",
                EXPECTED_ARCA_PACKAGE_ID in queries
            )
        }
    }

    // -------------------------------------------------------------------------
    // 5. MANAGE_EXTERNAL_STORAGE strictly confined to app-files
    // -------------------------------------------------------------------------

    @Test
    fun manageExternalStorage_declaredExclusivelyInAppFilesMainManifest() {
        val allManifests = collectAllSourceManifests()
        assertTrue("Expected >= 25 source manifests across 13 modules", allManifests.size >= 25)

        val holders = mutableListOf<String>()
        for ((relPath, doc) in allManifests) {
            if (PERMISSION_MANAGE_EXTERNAL_STORAGE in collectActiveUsesPermissions(doc)) {
                holders.add(relPath)
            }
        }
        assertEquals(
            "MANAGE_EXTERNAL_STORAGE must appear exclusively in app-files/src/main/AndroidManifest.xml",
            listOf("app-files/src/main/AndroidManifest.xml"),
            holders
        )
    }

    // -------------------------------------------------------------------------
    // 6. Zero INTERNET in all 7 offline flavors, all 13 main manifests & gradle
    // -------------------------------------------------------------------------

    @Test
    fun offlineFlavors_declareZeroInternetAcrossAllSevenAppsAndCoreModules() {
        for (mod in ALL_THIRTEEN_MODULES) {
            val mainManifest = parseXml(resolveRepoFile("$mod/src/main/AndroidManifest.xml"))
            val activePerms = collectActiveUsesPermissions(mainManifest)
            val leakedNetwork = activePerms.intersect(NETWORK_PERMISSIONS)
            assertTrue(
                "$mod/src/main/AndroidManifest.xml must declare zero network permissions, found: $leakedNetwork",
                leakedNetwork.isEmpty()
            )
        }

        for (appMod in OFFLINE_CAPABLE_APPS) {
            val offlineManifestFile = resolveRepoFile("$appMod/src/offline/AndroidManifest.xml")
            val offlineDoc = parseXml(offlineManifestFile)
            val activeOfflinePerms = collectActiveUsesPermissions(offlineDoc)
            val leakedOffline = activeOfflinePerms.intersect(NETWORK_PERMISSIONS)
            assertTrue(
                "$appMod/src/offline/AndroidManifest.xml must not add active network permissions: $leakedOffline",
                leakedOffline.isEmpty()
            )

            val removedOffline = collectRemovedUsesPermissions(offlineDoc)
            assertEquals(
                "$appMod/src/offline/AndroidManifest.xml must remove INTERNET and ACCESS_NETWORK_STATE via tools:node=\"remove\"",
                NETWORK_PERMISSIONS,
                removedOffline.intersect(NETWORK_PERMISSIONS)
            )

            val gradleText = resolveRepoFile("$appMod/build.gradle").readText(Charsets.UTF_8)
            assertTrue(
                "$appMod/build.gradle must declare distribution flavor dimension",
                gradleText.contains("flavorDimensions += 'distribution'")
            )
            assertTrue(
                "$appMod/build.gradle must declare offline product flavor",
                Regex("""(?m)^\s*offline\s*\{""").containsMatchIn(gradleText)
            )
            assertTrue(
                "$appMod/build.gradle must declare standard product flavor",
                Regex("""(?m)^\s*standard\s*\{""").containsMatchIn(gradleText)
            )
            assertDependenciesInfoDisabled(appMod, gradleText)
        }

        val suiteGradle = resolveRepoFile("app-suite/build.gradle").readText(Charsets.UTF_8)
        assertFalse(
            "app-suite/build.gradle must remain standard-only (no offline flavor)",
            Regex("""(?m)^\s*offline\s*\{""").containsMatchIn(suiteGradle)
        )
        assertDependenciesInfoDisabled("app-suite", suiteGradle)
        assertFalse(
            "app-suite must not have an offline AndroidManifest.xml",
            File(resolveRepoRoot(), "app-suite/src/offline/AndroidManifest.xml").exists()
        )

        val filesGradle = resolveRepoFile("app-files/build.gradle").readText(Charsets.UTF_8)
        val filesDepLines = filesGradle.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("//") }
        for (remoteArtifact in listOf("jsch", "smbj", "bcprov-jdk18on")) {
            val matches = filesDepLines.filter { it.contains(remoteArtifact, ignoreCase = true) }
            assertTrue("Expected $remoteArtifact in app-files/build.gradle", matches.isNotEmpty())
            assertTrue(
                "Remote artifact $remoteArtifact must stay strictly under standardImplementation: $matches",
                matches.all { it.startsWith("standardImplementation") }
            )
        }
    }

    // -------------------------------------------------------------------------
    // 7. Zero USE_EXACT_ALARM, MODE_WORLD_*, Log.*, unauthorized FLAG_MUTABLE
    // -------------------------------------------------------------------------

    @Test
    fun allThirteenModulesSrcMain_enforceSecurityHygieneAcrossManifestsAndSources() {
        val exactAlarmManifestHits = mutableListOf<String>()
        for ((relPath, doc) in collectAllSourceManifests()) {
            if (PERMISSION_USE_EXACT_ALARM in collectActiveUsesPermissions(doc)) {
                exactAlarmManifestHits.add(relPath)
            }
        }
        assertTrue(
            "USE_EXACT_ALARM is forbidden in all manifests, found: $exactAlarmManifestHits",
            exactAlarmManifestHits.isEmpty()
        )

        val exactAlarmSrcHits = mutableListOf<String>()
        val worldModeHits = mutableListOf<String>()
        val logHits = mutableListOf<String>()
        val flagMutableFiles = linkedMapOf<String, String>()

        val exactAlarmRegex = Regex("""\bUSE_EXACT_ALARM\b""")
        val worldModePrefixRegex = Regex("""\bMODE_WORLD_""")
        val logImportRegex = Regex("""(?m)^\s*import\s+android\.util\.Log\b""")
        val logCallRegex = Regex("""\bLog\.(?:v|d|i|w|e|wtf|println|isLoggable)\s*\(""")
        val flagMutableRegex = Regex("""\bFLAG_MUTABLE\b""")

        for (mod in ALL_THIRTEEN_MODULES) {
            val srcMain = resolveRepoFile("$mod/src/main")
            srcMain.walkTopDown()
                .filter { it.isFile && it.extension.lowercase(Locale.ROOT) in JVM_EXTENSIONS }
                .forEach { file ->
                    val relPath = file.relativeTo(resolveRepoRoot()).invariantSeparatorsPath
                    val text = file.readText(Charsets.UTF_8)
                    if (exactAlarmRegex.containsMatchIn(text)) {
                        exactAlarmSrcHits.add(relPath)
                    }
                    if (worldModePrefixRegex.containsMatchIn(text)) {
                        worldModeHits.add(relPath)
                    }
                    if (logImportRegex.containsMatchIn(text) || logCallRegex.containsMatchIn(text)) {
                        logHits.add(relPath)
                    }
                    if (flagMutableRegex.containsMatchIn(text)) {
                        flagMutableFiles[relPath] = text
                    }
                }
        }

        assertTrue("USE_EXACT_ALARM found in src/main sources: $exactAlarmSrcHits", exactAlarmSrcHits.isEmpty())
        assertTrue("World-accessible file mode found in src/main sources: $worldModeHits", worldModeHits.isEmpty())
        assertTrue("android.util.Log usage found in src/main sources: $logHits", logHits.isEmpty())

        // Android 12+ mandates FLAG_MUTABLE only for RemoteInput inline replies and PackageInstaller.Session.commit.
        // Every other module and file must have zero FLAG_MUTABLE, and both allowlisted sites must remain explicit
        // component intents targeting android:exported="false" internal BroadcastReceivers with API 31+ guards.
        val unauthorizedMutable = flagMutableFiles.keys - ALLOWED_EXPLICIT_MUTABLE_FILES
        assertTrue(
            "Unauthorized FLAG_MUTABLE found outside Android-mandated explicit-component sites: $unauthorizedMutable",
            unauthorizedMutable.isEmpty()
        )

        flagMutableFiles[SMS_NOTIFICATION_HELPER_PATH]?.let { smsSrc ->
            assertTrue(
                "SmsNotificationHelper FLAG_MUTABLE must be guarded by Build.VERSION_CODES.S",
                smsSrc.contains("Build.VERSION.SDK_INT >= Build.VERSION_CODES.S")
            )
            assertTrue(
                "SmsNotificationHelper FLAG_MUTABLE must target explicit SmsActionReceiver for RemoteInput",
                smsSrc.contains("Intent(context, SmsActionReceiver::class.java)") &&
                    smsSrc.contains("addRemoteInput(")
            )
            val messagesManifest = parseXml(resolveRepoFile("app-messages/src/main/AndroidManifest.xml"))
            val smsActionReceiver = findComponent(messagesManifest, "receiver", ".receiver.SmsActionReceiver")
            assertNotNull("SmsActionReceiver missing in app-messages manifest", smsActionReceiver)
            assertEquals("false", smsActionReceiver!!.getAttributeNS(ANDROID_NS, "exported"))
        }

        flagMutableFiles[SUITE_PACKAGE_INSTALLER_PATH]?.let { installerSrc ->
            assertTrue(
                "SuitePackageInstaller FLAG_MUTABLE must be guarded by Build.VERSION_CODES.S",
                installerSrc.contains("Build.VERSION.SDK_INT >= Build.VERSION_CODES.S")
            )
            val hasExplicitReceiver =
                installerSrc.contains("Intent(context, SuiteInstallResultReceiver::class.java)") ||
                    installerSrc.contains("ComponentName(context, SuiteInstallResultReceiver::class.java)")
            assertTrue(
                "SuitePackageInstaller FLAG_MUTABLE must explicitly target SuiteInstallResultReceiver",
                hasExplicitReceiver &&
                    installerSrc.contains("session.commit(pendingIntent.intentSender)")
            )
            val suiteManifest = parseXml(resolveRepoFile("app-suite/src/main/AndroidManifest.xml"))
            val installReceiver = findComponent(suiteManifest, "receiver", ".installer.SuiteInstallResultReceiver")
            assertNotNull("SuiteInstallResultReceiver missing in app-suite manifest", installReceiver)
            assertEquals("false", installReceiver!!.getAttributeNS(ANDROID_NS, "exported"))
        }
    }

    // -------------------------------------------------------------------------
    // 8. Hardened backup, cleartext traffic, XML rules & sandbox isolation
    // -------------------------------------------------------------------------

    @Test
    fun allEightAppManifests_enforceHardenedBackupCleartextNetworkAndXmlSecurityConfig() {
        val unsafeFilePathRegex = Regex(
            "<root-path\\b|<files-path\\b[^>]*\\bpath\\s*=\\s*\"\\.\"",
            RegexOption.IGNORE_CASE
        )

        for (appMod in ALL_EIGHT_APPS) {
            val manifest = parseXml(resolveRepoFile("$appMod/src/main/AndroidManifest.xml"))
            val applications = manifest.getElementsByTagName("application")
            assertEquals("$appMod must declare exactly one <application>", 1, applications.length)
            val appEl = applications.item(0) as Element

            assertEquals(
                "$appMod must set android:allowBackup=\"false\"",
                "false",
                appEl.getAttributeNS(ANDROID_NS, "allowBackup")
            )
            assertEquals(
                "$appMod must set android:usesCleartextTraffic=\"false\"",
                "false",
                appEl.getAttributeNS(ANDROID_NS, "usesCleartextTraffic")
            )
            assertEquals(
                "$appMod must wire @xml/network_security_config",
                "@xml/network_security_config",
                appEl.getAttributeNS(ANDROID_NS, "networkSecurityConfig")
            )
            assertEquals(
                "$appMod must wire @xml/data_extraction_rules",
                "@xml/data_extraction_rules",
                appEl.getAttributeNS(ANDROID_NS, "dataExtractionRules")
            )
            assertEquals(
                "$appMod must wire @xml/backup_rules",
                "@xml/backup_rules",
                appEl.getAttributeNS(ANDROID_NS, "fullBackupContent")
            )

            val nscDoc = parseXml(resolveRepoFile("$appMod/src/main/res/xml/network_security_config.xml"))
            val baseConfigs = nscDoc.getElementsByTagName("base-config")
            assertEquals("$appMod network_security_config must define one <base-config>", 1, baseConfigs.length)
            val baseConfig = baseConfigs.item(0) as Element
            assertEquals(
                "$appMod network_security_config must set cleartextTrafficPermitted=\"false\"",
                "false",
                baseConfig.getAttribute("cleartextTrafficPermitted")
            )
            val certNodes = nscDoc.getElementsByTagName("certificates")
            assertTrue("$appMod network_security_config must declare system trust anchor", certNodes.length >= 1)
            for (i in 0 until certNodes.length) {
                val cert = certNodes.item(i) as Element
                assertEquals(
                    "$appMod network_security_config must trust only system CAs",
                    "system",
                    cert.getAttribute("src")
                )
            }

            val derDoc = parseXml(resolveRepoFile("$appMod/src/main/res/xml/data_extraction_rules.xml"))
            val cloudBackups = derDoc.getElementsByTagName("cloud-backup")
            val deviceTransfers = derDoc.getElementsByTagName("device-transfer")
            assertEquals("$appMod data_extraction_rules missing <cloud-backup>", 1, cloudBackups.length)
            assertEquals("$appMod data_extraction_rules missing <device-transfer>", 1, deviceTransfers.length)
            assertTrue(
                "$appMod <cloud-backup> must declare <exclude> rules",
                childElements(cloudBackups.item(0) as Element, "exclude").isNotEmpty()
            )
            assertTrue(
                "$appMod <device-transfer> must declare <exclude> rules",
                childElements(deviceTransfers.item(0) as Element, "exclude").isNotEmpty()
            )

            val backupDoc = parseXml(resolveRepoFile("$appMod/src/main/res/xml/backup_rules.xml"))
            assertTrue(
                "$appMod backup_rules.xml must declare <exclude> rules",
                backupDoc.getElementsByTagName("exclude").length > 0
            )

            val filePathsFile = File(resolveRepoRoot(), "$appMod/src/main/res/xml/file_paths.xml")
            if (filePathsFile.exists()) {
                val filePathsText = filePathsFile.readText(Charsets.UTF_8)
                assertFalse(
                    "$appMod file_paths.xml must not expose root-path or files-path=\".\"",
                    unsafeFilePathRegex.containsMatchIn(filePathsText)
                )
            }
        }

        val messagesManifest = parseXml(resolveRepoFile("app-messages/src/main/AndroidManifest.xml"))
        val sandboxService = findComponent(messagesManifest, "service", ".sandbox.GuestAttachmentSandboxService")
        assertNotNull("GuestAttachmentSandboxService missing in app-messages manifest", sandboxService)
        assertEquals("true", sandboxService!!.getAttributeNS(ANDROID_NS, "isolatedProcess"))
        assertEquals("false", sandboxService.getAttributeNS(ANDROID_NS, "exported"))
    }

    // -------------------------------------------------------------------------
    // 9. PharosVaultDocumentsProvider gated on unlock + exposeInDocumentsProvider
    // -------------------------------------------------------------------------

    @Test
    fun vaultDocumentsProvider_gatedOnExposeFlagUnlockSessionAndManageDocumentsPermission() {
        val filesManifest = parseXml(resolveRepoFile("app-files/src/main/AndroidManifest.xml"))
        val provider = findComponent(filesManifest, "provider", ".vault.PharosVaultDocumentsProvider")
        assertNotNull("PharosVaultDocumentsProvider missing in app-files manifest", provider)
        assertEquals("\${applicationId}.vault.documents", provider!!.getAttributeNS(ANDROID_NS, "authorities"))
        assertEquals("true", provider.getAttributeNS(ANDROID_NS, "exported"))
        assertEquals("true", provider.getAttributeNS(ANDROID_NS, "grantUriPermissions"))
        assertEquals(
            "android.permission.MANAGE_DOCUMENTS",
            provider.getAttributeNS(ANDROID_NS, "permission")
        )
        assertTrue(
            "PharosVaultDocumentsProvider must declare DOCUMENTS_PROVIDER intent-filter",
            childElements(provider, "intent-filter").any {
                filterHasAction(it, "android.content.action.DOCUMENTS_PROVIDER")
            }
        )

        val providerSrc = resolveRepoFile(
            "app-files/src/main/java/team/pharos/files/vault/PharosVaultDocumentsProvider.kt"
        ).readText(Charsets.UTF_8)
        assertTrue(
            "PharosVaultDocumentsProvider must gate child exposure on both expose flag and unlock state",
            providerSrc.contains("exposeInDocumentsProvider && isUnlocked")
        )
        assertTrue(
            "queryRoots must filter vaults by exposeInDocumentsProvider",
            providerSrc.contains("listVaults().filter { it.exposeInDocumentsProvider }")
        )
        assertTrue(
            "findExposedVault must reject unexposed vaults",
            providerSrc.contains("if (!info.exposeInDocumentsProvider) throw FileNotFoundException(")
        )
        assertTrue(
            "tryGetUnlockedVault must gate on exposeInDocumentsProvider and active non-wiped session handle",
            providerSrc.contains("if (!info.exposeInDocumentsProvider) return null") &&
                providerSrc.contains("VaultSessionManager.getActiveHandle(info.vaultId)") &&
                providerSrc.contains("!handle.isWiped")
        )
        assertTrue(
            "requireUnlockedVault must call findExposedVault and throw when locked",
            providerSrc.contains("private fun requireUnlockedVault(") &&
                providerSrc.contains("val info = findExposedVault(ctx, vaultId)") &&
                providerSrc.contains("throw FileNotFoundException(\"Vault is locked\")")
        )
        assertTrue(
            "Streaming pipe wrappers must revoke access when handle.isWiped flips true",
            providerSrc.contains("if (handle.isWiped) throw IllegalStateException(\"Vault is locked\")")
        )

        val registrySrc = resolveRepoFile(
            "app-files/src/main/java/team/pharos/files/vault/DirectoryVaultRegistry.kt"
        ).readText(Charsets.UTF_8)
        assertTrue(
            "DirectoryVaultRegistry must default exposeInDocumentsProvider to false (opt-in)",
            registrySrc.contains("exposeInDocumentsProvider = existing?.exposeInDocumentsProvider ?: false")
        )
    }

    // -------------------------------------------------------------------------
    // 10. Zero retired legacy / Clock VM jargon regexes across all prod sources
    // -------------------------------------------------------------------------

    @Test
    fun retiredLegacyAndClockJargonRegexes_haveZeroOccurrencesAcrossAllThirteenProdTrees() {
        val offenders = mutableListOf<String>()
        val retiredIdentifiers = listOf(
            "LEGACY_JARGON_TERM_REGEX",
            "CLOCK_VM_TECHNICAL_JARGON_REGEX"
        )
        val prodSubtrees = listOf("src/main", "src/standard", "src/offline")

        for (mod in ALL_THIRTEEN_MODULES) {
            for (subtree in prodSubtrees) {
                val dir = File(resolveRepoRoot(), "$mod/$subtree")
                if (!dir.isDirectory) continue
                dir.walkTopDown()
                    .filter { it.isFile && it.extension.lowercase(Locale.ROOT) in JVM_EXTENSIONS }
                    .forEach { file ->
                        val text = file.readText(Charsets.UTF_8)
                        for (identifier in retiredIdentifiers) {
                            if (text.contains(identifier)) {
                                val rel = file.relativeTo(resolveRepoRoot()).invariantSeparatorsPath
                                offenders.add("$rel contains $identifier")
                            }
                        }
                    }
            }
        }

        assertTrue(
            "Retired technical jargon regexes must not exist in prod sources: $offenders",
            offenders.isEmpty()
        )
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private fun assertDependenciesInfoDisabled(moduleName: String, gradleText: String) {
        val block = Regex("""dependenciesInfo\s*\{([^}]*)\}""", setOf(RegexOption.DOT_MATCHES_ALL))
            .find(gradleText)
        assertNotNull("$moduleName/build.gradle missing dependenciesInfo block", block)
        val body = block!!.groupValues[1]
        assertTrue(
            "$moduleName/build.gradle must set includeInApk = false",
            Regex("""includeInApk\s*=?\s*false""").containsMatchIn(body)
        )
        assertTrue(
            "$moduleName/build.gradle must set includeInBundle = false",
            Regex("""includeInBundle\s*=?\s*false""").containsMatchIn(body)
        )
    }

    private fun collectAllSourceManifests(): List<Pair<String, Document>> {
        val root = resolveRepoRoot()
        val result = mutableListOf<Pair<String, Document>>()
        val variants = listOf("main", "standard", "offline")
        for (mod in ALL_THIRTEEN_MODULES) {
            for (variant in variants) {
                val relPath = "$mod/src/$variant/AndroidManifest.xml"
                val file = File(root, relPath)
                if (file.isFile) {
                    result.add(relPath to parseXml(file))
                }
            }
        }
        return result
    }

    private fun collectActiveUsesPermissions(document: Document): Set<String> {
        val perms = linkedSetOf<String>()
        for (tag in listOf("uses-permission", "uses-permission-sdk-23")) {
            val nodes = document.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                val el = nodes.item(i) as? Element ?: continue
                if (el.getAttributeNS(TOOLS_NS, "node") == "remove") continue
                val name = el.getAttributeNS(ANDROID_NS, "name")
                if (name.isNotBlank()) perms.add(name)
            }
        }
        return perms
    }

    private fun collectRemovedUsesPermissions(document: Document): Set<String> {
        val perms = linkedSetOf<String>()
        for (tag in listOf("uses-permission", "uses-permission-sdk-23")) {
            val nodes = document.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                val el = nodes.item(i) as? Element ?: continue
                if (el.getAttributeNS(TOOLS_NS, "node") != "remove") continue
                val name = el.getAttributeNS(ANDROID_NS, "name")
                if (name.isNotBlank()) perms.add(name)
            }
        }
        return perms
    }

    private fun collectQueriedPackages(document: Document): Set<String> {
        val result = linkedSetOf<String>()
        val queriesNodes = document.getElementsByTagName("queries")
        for (i in 0 until queriesNodes.length) {
            val queriesEl = queriesNodes.item(i) as? Element ?: continue
            for (pkgEl in childElements(queriesEl, "package")) {
                val name = pkgEl.getAttributeNS(ANDROID_NS, "name")
                if (name.isNotBlank()) result.add(name)
            }
        }
        return result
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

    private fun parseXml(file: File): Document {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        }
        return factory.newDocumentBuilder().parse(file)
    }

    private val repoRoot: File by lazy { locateRepoRoot() }

    private fun resolveRepoFile(repoRelPath: String): File {
        val target = File(repoRoot, repoRelPath)
        assertTrue("Expected repository file to exist: $repoRelPath", target.exists())
        return target
    }

    private fun resolveRepoRoot(): File = repoRoot

    private fun locateRepoRoot(): File {
        val seeds = listOf(File(".").absoluteFile.normalize(), File(".").canonicalFile)
        for (seed in seeds) {
            var dir: File? = seed
            repeat(6) {
                val candidate = dir ?: return@repeat
                val isRoot = File(candidate, "settings.gradle").isFile ||
                    File(candidate, "settings.gradle.kts").isFile ||
                    File(candidate, "gradlew.bat").isFile
                if (isRoot) return candidate
                dir = candidate.parentFile
            }
        }
        fail("Could not locate repository root from ${File(".").absolutePath}")
        throw IllegalStateException("Unreachable")
    }

    private companion object {
        const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
        const val TOOLS_NS = "http://schemas.android.com/tools"
        const val ACTION_VIEW = "android.intent.action.VIEW"
        const val CATEGORY_DEFAULT = "android.intent.category.DEFAULT"
        const val CATEGORY_BROWSABLE = "android.intent.category.BROWSABLE"

        const val EXPECTED_ARCA_PACKAGE_ID = "org.arca.viewer"
        const val EXPECTED_ARCA_CERT_SHA256_LOWER =
            "3b3b819dea6a02ffdea05ac7ce53df9b2bdf004dac3082c048557383cfaf737e"
        const val EXPECTED_ARCA_CERT_SHA256_FORMATTED =
            "3B:3B:81:9D:EA:6A:02:FF:DE:A0:5A:C7:CE:53:DF:9B:2B:DF:00:4D:AC:30:82:C0:48:55:73:83:CF:AF:73:7E"

        const val PERMISSION_MANAGE_EXTERNAL_STORAGE = "android.permission.MANAGE_EXTERNAL_STORAGE"
        const val PERMISSION_USE_EXACT_ALARM = "android.permission.USE_EXACT_ALARM"

        val NETWORK_PERMISSIONS = setOf(
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE"
        )

        val OFFLINE_CAPABLE_APPS = listOf(
            "app-contacts",
            "app-dialer",
            "app-messages",
            "app-notes",
            "app-calendar",
            "app-clock",
            "app-files"
        )

        val ALL_EIGHT_APPS = OFFLINE_CAPABLE_APPS + "app-suite"

        val ALL_CORE_MODULES = listOf(
            "core/common",
            "core/crypto",
            "core/design",
            "core/interop",
            "core/sync"
        )

        val ALL_THIRTEEN_MODULES = ALL_EIGHT_APPS + ALL_CORE_MODULES

        val JVM_EXTENSIONS = setOf("kt", "java")

        const val SMS_NOTIFICATION_HELPER_PATH =
            "app-messages/src/main/java/team/pharos/messages/receiver/SmsNotificationHelper.kt"
        const val SUITE_PACKAGE_INSTALLER_PATH =
            "app-suite/src/main/java/team/pharos/suite/installer/SuitePackageInstaller.kt"

        val ALLOWED_EXPLICIT_MUTABLE_FILES = setOf(
            SMS_NOTIFICATION_HELPER_PATH,
            SUITE_PACKAGE_INSTALLER_PATH
        )
    }
}
