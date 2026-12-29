package team.pharos.notes

import android.content.Intent
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import team.pharos.notes.core.NoteBadgeCatalog
import team.pharos.notes.core.NoteFontStyle
import team.pharos.notes.core.NoteItem
import team.pharos.notes.core.NotePaperStyle
import team.pharos.notes.core.computeManualSortUpdates
import team.pharos.notes.core.moveChecklistLine
import team.pharos.notes.data.PharosNotesDatabase
import team.pharos.notes.reminder.NoteBootReceiver
import team.pharos.notes.reminder.NoteReminderPreset
import team.pharos.notes.reminder.NoteReminderScheduler
import team.pharos.notes.widget.COLOR_WIDGET_BAR_LOCKED
import team.pharos.notes.widget.COLOR_WIDGET_SURFACE_DEFAULT
import team.pharos.notes.widget.blendSubtleStickyTint
import team.pharos.notes.widget.buildNoteOpenUri
import team.pharos.notes.widget.buildQuickCreateUri
import team.pharos.notes.widget.formatWidgetNotePreview
import team.pharos.notes.widget.resolveWidgetAccentBarColor

class NotesEasyParityPart1Wave14BTest {

    // --- Room MIGRATION_2_3 ---

    @Test
    fun migration2To3Statements_addAllFiveColumnsAndReminderIndexNonDestructively() {
        val statements = PharosNotesDatabase.MIGRATION_2_3_STATEMENTS
        assertEquals(2, PharosNotesDatabase.MIGRATION_2_3.startVersion)
        assertEquals(3, PharosNotesDatabase.MIGRATION_2_3.endVersion)
        assertEquals(6, statements.size)

        val joined = statements.joinToString("\n")
        assertTrue(
            "Expected reminderAtMillis ALTER TABLE with DEFAULT NULL",
            statements.any {
                it.contains("ALTER TABLE") &&
                    it.contains("reminderAtMillis") &&
                    it.contains("INTEGER") &&
                    it.contains("DEFAULT NULL")
            },
        )
        assertTrue(
            "Expected manualSortOrder ALTER TABLE with NOT NULL DEFAULT 0",
            statements.any {
                it.contains("ALTER TABLE") &&
                    it.contains("manualSortOrder") &&
                    it.contains("INTEGER NOT NULL DEFAULT 0")
            },
        )
        assertTrue(
            "Expected paperStyle ALTER TABLE with NOT NULL DEFAULT 'PLAIN'",
            statements.any {
                it.contains("ALTER TABLE") &&
                    it.contains("paperStyle") &&
                    it.contains("TEXT NOT NULL DEFAULT 'PLAIN'")
            },
        )
        assertTrue(
            "Expected fontStyle ALTER TABLE with NOT NULL DEFAULT 'DEFAULT'",
            statements.any {
                it.contains("ALTER TABLE") &&
                    it.contains("fontStyle") &&
                    it.contains("TEXT NOT NULL DEFAULT 'DEFAULT'")
            },
        )
        assertTrue(
            "Expected badgeKey ALTER TABLE with NOT NULL DEFAULT ''",
            statements.any {
                it.contains("ALTER TABLE") &&
                    it.contains("badgeKey") &&
                    it.contains("TEXT NOT NULL DEFAULT ''")
            },
        )
        assertTrue(
            "Expected non-destructive reminderAtMillis index creation",
            statements.any {
                it.contains("CREATE INDEX IF NOT EXISTS") &&
                    it.contains("index_notes_reminderAtMillis") &&
                    it.contains("reminderAtMillis")
            },
        )

        val destructiveRegex = Regex("""\b(DROP|DELETE|TRUNCATE|REPLACE)\b""", RegexOption.IGNORE_CASE)
        for (sql in statements) {
            assertFalse(
                "MIGRATION_2_3 must not contain destructive SQL: $sql",
                destructiveRegex.containsMatchIn(sql),
            )
        }
        assertFalse(
            "MIGRATION_2_3 must not drop or alter notes_fts",
            joined.contains("notes_fts", ignoreCase = true),
        )
    }

    // --- NotePaperStyle, NoteFontStyle, NoteBadgeCatalog ---

    @Test
    fun notePaperStyleFromStorage_parsesCaseInsensitivelyAndFallsBackToPlain() {
        assertEquals(
            listOf(
                NotePaperStyle.PLAIN,
                NotePaperStyle.LINED,
                NotePaperStyle.GRID,
                NotePaperStyle.DOTS,
                NotePaperStyle.WARM_PAPER,
                NotePaperStyle.SLATE_PAPER,
            ),
            NotePaperStyle.entries,
        )
        for (style in NotePaperStyle.entries) {
            assertEquals(style, NotePaperStyle.fromStorage(style.name))
            assertEquals(style, NotePaperStyle.fromStorage("  ${style.name.lowercase()}  "))
        }
        assertEquals(NotePaperStyle.PLAIN, NotePaperStyle.fromStorage(null))
        assertEquals(NotePaperStyle.PLAIN, NotePaperStyle.fromStorage(""))
        assertEquals(NotePaperStyle.PLAIN, NotePaperStyle.fromStorage("   "))
        assertEquals(NotePaperStyle.PLAIN, NotePaperStyle.fromStorage("UNKNOWN_PAPER"))
    }

    @Test
    fun noteFontStyleFromStorage_parsesCaseInsensitivelyAndFallsBackToDefault() {
        assertEquals(
            listOf(
                NoteFontStyle.DEFAULT,
                NoteFontStyle.SERIF,
                NoteFontStyle.MONO,
                NoteFontStyle.ROUNDED,
            ),
            NoteFontStyle.entries,
        )
        for (style in NoteFontStyle.entries) {
            assertEquals(style, NoteFontStyle.fromStorage(style.name))
            assertEquals(style, NoteFontStyle.fromStorage(" ${style.name.lowercase()} "))
        }
        assertEquals(NoteFontStyle.DEFAULT, NoteFontStyle.fromStorage(null))
        assertEquals(NoteFontStyle.DEFAULT, NoteFontStyle.fromStorage(""))
        assertEquals(NoteFontStyle.DEFAULT, NoteFontStyle.fromStorage("   "))
        assertEquals(NoteFontStyle.DEFAULT, NoteFontStyle.fromStorage("COMIC_SANS"))
    }

    @Test
    fun noteBadgeCatalog_exposesTwelveUniqueValidKeysWithZeroEmojis() {
        val keys = NoteBadgeCatalog.keys
        assertEquals(12, keys.size)
        assertEquals(12, keys.toSet().size)

        for (key in keys) {
            assertTrue("Expected valid badge key: $key", NoteBadgeCatalog.isValidKey(key))
            assertEquals(key, NoteBadgeCatalog.normalizeKey("  ${key.uppercase()}  "))
            assertFalse("Badge key must not contain emoji: $key", containsEmoji(key))

            val enLabel = NoteBadgeCatalog.labelFor(key, isRussian = false)
            val ruLabel = NoteBadgeCatalog.labelFor(key, isRussian = true)
            assertTrue("Missing EN label for $key", enLabel.isNotBlank())
            assertTrue("Missing RU label for $key", ruLabel.isNotBlank())
            assertFalse("EN label must not contain emoji: $enLabel", containsEmoji(enLabel))
            assertFalse("RU label must not contain emoji: $ruLabel", containsEmoji(ruLabel))
        }

        assertFalse(NoteBadgeCatalog.isValidKey(""))
        assertFalse(NoteBadgeCatalog.isValidKey("nonexistent"))
        assertEquals("", NoteBadgeCatalog.normalizeKey(null))
        assertEquals("", NoteBadgeCatalog.normalizeKey("unknown"))
        assertEquals("", NoteBadgeCatalog.labelFor("unknown", isRussian = false))
        assertEquals("", NoteBadgeCatalog.labelFor("unknown", isRussian = true))
    }

    // --- moveChecklistLine ---

    @Test
    fun moveChecklistLine_movesUpAndDownWhilePreservingNonChecklistLinesAndCodeFences() {
        val original = listOf(
            "# Sprint Plan",
            "- [ ] First task",
            "Regular paragraph line",
            "- [x] Second task",
            "```markdown",
            "- [ ] Code fence checkbox stays untouched",
            "```",
            "- [ ] Third task",
        ).joinToString("\n")

        val movedDown = moveChecklistLine(original, fromChecklistIndex = 0, toChecklistIndex = 2)
        val expectedDown = listOf(
            "# Sprint Plan",
            "- [x] Second task",
            "Regular paragraph line",
            "- [ ] Third task",
            "```markdown",
            "- [ ] Code fence checkbox stays untouched",
            "```",
            "- [ ] First task",
        ).joinToString("\n")
        assertEquals(expectedDown, movedDown)

        val movedUp = moveChecklistLine(expectedDown, fromChecklistIndex = 2, toChecklistIndex = 0)
        assertEquals(original, movedUp)

        // Clamping target index into 0..lastIndex
        val clampedToEnd = moveChecklistLine(original, fromChecklistIndex = 0, toChecklistIndex = 99)
        assertEquals(expectedDown, clampedToEnd)
        val clampedToStart = moveChecklistLine(expectedDown, fromChecklistIndex = 2, toChecklistIndex = -5)
        assertEquals(original, clampedToStart)

        // CRLF preservation
        val crlf = "- [ ] A\r\nNote\r\n- [x] B\r\n"
        assertEquals("- [x] B\r\nNote\r\n- [ ] A\r\n", moveChecklistLine(crlf, 0, 1))
    }

    @Test
    fun moveChecklistLine_isNoOpOnInvalidOrTrivialInputs() {
        assertEquals("", moveChecklistLine("", 0, 1))
        val singleItem = "# Title\n- [ ] Only item"
        assertEquals(singleItem, moveChecklistLine(singleItem, 0, 0))
        assertEquals(singleItem, moveChecklistLine(singleItem, 0, 1))

        val twoItems = "- [ ] Alpha\n- [x] Beta"
        assertEquals(twoItems, moveChecklistLine(twoItems, -1, 0))
        assertEquals(twoItems, moveChecklistLine(twoItems, 2, 0))
        assertEquals(twoItems, moveChecklistLine(twoItems, 1, 1))
        assertEquals(twoItems, moveChecklistLine(twoItems, 0, -3))
        assertEquals(twoItems, moveChecklistLine(twoItems, 1, 10))
    }

    // --- computeManualSortUpdates ---

    @Test
    fun computeManualSortUpdates_skipsNonPositiveAndDuplicatesWithDeterministicOrder() {
        assertTrue(computeManualSortUpdates(emptyList()).isEmpty())
        assertTrue(computeManualSortUpdates(listOf(0L, -1L, -99L, Long.MIN_VALUE)).isEmpty())

        val result = computeManualSortUpdates(listOf(42L, 0L, 7L, -3L, 42L, 19L, 7L, 5L))
        assertEquals(
            listOf(
                42L to 0,
                7L to 1,
                19L to 2,
                5L to 3,
            ),
            result,
        )
    }

    // --- NoteReminderScheduler ---

    @Test
    fun reminderScheduler_computesSnoozeAndHandlesOverflowAndInvalidDelay() {
        val now = 1_700_000_000_000L
        assertEquals(
            now + NoteReminderScheduler.SNOOZE_15M_MILLIS,
            NoteReminderScheduler.computeSnoozeTriggerMillis(now),
        )
        assertEquals(
            now + 60_000L,
            NoteReminderScheduler.computeSnoozeTriggerMillis(now, 60_000L),
        )
        assertEquals(
            now + NoteReminderScheduler.SNOOZE_15M_MILLIS,
            NoteReminderScheduler.computeSnoozeTriggerMillis(now, 0L),
        )
        assertEquals(
            now + NoteReminderScheduler.SNOOZE_15M_MILLIS,
            NoteReminderScheduler.computeSnoozeTriggerMillis(now, -5_000L),
        )
        assertEquals(
            Long.MAX_VALUE,
            NoteReminderScheduler.computeSnoozeTriggerMillis(Long.MAX_VALUE - 1_000L),
        )
    }

    @Test
    fun reminderScheduler_resolveNotificationTitleNeverLeaksLockedTitle() {
        val secretTitle = "Bank Vault PIN 948201"
        val lockedEn = NoteReminderScheduler.resolveNotificationTitle(
            rawTitle = secretTitle,
            isLocked = true,
            isRussian = false,
        )
        val lockedRu = NoteReminderScheduler.resolveNotificationTitle(
            rawTitle = secretTitle,
            isLocked = true,
            isRussian = true,
        )

        assertEquals("Reminder for locked note", lockedEn)
        assertEquals("Напоминание о защищённой заметке", lockedRu)
        assertFalse(lockedEn.contains("Bank", ignoreCase = true))
        assertFalse(lockedEn.contains("948201"))
        assertFalse(lockedRu.contains("Bank", ignoreCase = true))
        assertFalse(lockedRu.contains("948201"))

        assertEquals(
            "Quarterly Review",
            NoteReminderScheduler.resolveNotificationTitle("  Quarterly\nReview  ", isLocked = false, isRussian = false),
        )
        assertEquals(
            "Note reminder",
            NoteReminderScheduler.resolveNotificationTitle("   \n\t ", isLocked = false, isRussian = false),
        )
        assertEquals(
            "Напоминание о заметке",
            NoteReminderScheduler.resolveNotificationTitle("", isLocked = false, isRussian = true),
        )
    }

    @Test
    fun reminderScheduler_shouldScheduleExactMatchesApi30AndApi31PlusTruthTable() {
        assertTrue(NoteReminderScheduler.shouldScheduleExact(sdkInt = 29, canScheduleExactAlarms = false))
        assertTrue(NoteReminderScheduler.shouldScheduleExact(sdkInt = 30, canScheduleExactAlarms = false))
        assertTrue(NoteReminderScheduler.shouldScheduleExact(sdkInt = 30, canScheduleExactAlarms = true))
        assertFalse(NoteReminderScheduler.shouldScheduleExact(sdkInt = 31, canScheduleExactAlarms = false))
        assertTrue(NoteReminderScheduler.shouldScheduleExact(sdkInt = 31, canScheduleExactAlarms = true))
        assertFalse(NoteReminderScheduler.shouldScheduleExact(sdkInt = 34, canScheduleExactAlarms = false))
        assertTrue(NoteReminderScheduler.shouldScheduleExact(sdkInt = 34, canScheduleExactAlarms = true))
    }

    @Test
    fun reminderScheduler_computePresetTriggerMillisComputesDeterministicTargets() {
        val zone = ZoneId.of("UTC")
        val morningNow = ZonedDateTime.of(2026, 6, 15, 10, 30, 0, 0, zone).toInstant().toEpochMilli()
        val eveningNow = ZonedDateTime.of(2026, 6, 15, 19, 0, 0, 0, zone).toInstant().toEpochMilli()

        assertEquals(
            morningNow + 3_600_000L,
            NoteReminderScheduler.computePresetTriggerMillis(NoteReminderPreset.IN_1_HOUR, morningNow, zone),
        )
        assertEquals(
            ZonedDateTime.of(2026, 6, 15, 19, 0, 0, 0, zone).toInstant().toEpochMilli(),
            NoteReminderScheduler.computePresetTriggerMillis(NoteReminderPreset.THIS_EVENING_19, morningNow, zone),
        )
        assertEquals(
            ZonedDateTime.of(2026, 6, 16, 19, 0, 0, 0, zone).toInstant().toEpochMilli(),
            NoteReminderScheduler.computePresetTriggerMillis(NoteReminderPreset.THIS_EVENING_19, eveningNow, zone),
        )
        assertEquals(
            ZonedDateTime.of(2026, 6, 16, 9, 0, 0, 0, zone).toInstant().toEpochMilli(),
            NoteReminderScheduler.computePresetTriggerMillis(NoteReminderPreset.TOMORROW_MORNING_9, morningNow, zone),
        )

        assertTrue(NoteBootReceiver.isRescheduleAction(Intent.ACTION_BOOT_COMPLETED, sdkInt = 30))
        assertFalse(
            NoteBootReceiver.isRescheduleAction(
                "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
                sdkInt = 30,
            ),
        )
        assertTrue(
            NoteBootReceiver.isRescheduleAction(
                "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
                sdkInt = 31,
            ),
        )
    }

    // --- Widget Helpers & Privacy Invariants ---

    @Test
    fun widgetHelpers_neverLeakLockedOrEncryptedContentAndBuildSafeUris() {
        val lockedNote = NoteItem(
            id = 10L,
            uid = "locked-10",
            notebookId = 1L,
            title = "Secret Recovery Phrase",
            contentMarkdown = "alpha bravo charlie delta",
            colorArgb = 0xFFCC4400.toInt(),
            isLocked = true,
            hasEncryptedPayload = false,
        )
        val encryptedOnlyNote = NoteItem(
            id = 11L,
            uid = "enc-11",
            notebookId = 1L,
            title = "Ciphertext Metadata",
            contentMarkdown = "ENC_V1:AABBCCDDEEFF",
            colorArgb = 0xFF336699.toInt(),
            isLocked = false,
            hasEncryptedPayload = true,
        )
        val maskedLabel = "Locked note"
        val untitledLabel = "Untitled"

        val lockedPreview = formatWidgetNotePreview(lockedNote, maskedLabel, untitledLabel)
        assertEquals(maskedLabel to "", lockedPreview)
        assertFalse(lockedPreview.first.contains("Secret"))
        assertFalse(lockedPreview.second.contains("alpha"))

        val encryptedPreview = formatWidgetNotePreview(encryptedOnlyNote, maskedLabel, untitledLabel)
        assertEquals(maskedLabel to "", encryptedPreview)
        assertFalse(encryptedPreview.first.contains("Ciphertext"))
        assertFalse(encryptedPreview.second.contains("ENC_V1"))

        // Locked/encrypted notes must not leak custom card color onto the home screen
        assertEquals(
            COLOR_WIDGET_SURFACE_DEFAULT,
            blendSubtleStickyTint(
                baseColorArgb = COLOR_WIDGET_SURFACE_DEFAULT,
                noteColorArgb = lockedNote.colorArgb,
                isLocked = true,
                hasEncryptedPayload = false,
            ),
        )
        assertEquals(
            COLOR_WIDGET_BAR_LOCKED,
            resolveWidgetAccentBarColor(
                noteColorArgb = encryptedOnlyNote.colorArgb,
                isLocked = false,
                hasEncryptedPayload = true,
            ),
        )

        val normalNote = NoteItem(
            id = 12L,
            uid = "plain-12",
            notebookId = 1L,
            title = "",
            contentMarkdown = "# Heading\n- [ ] Buy **milk**\nSee [[Groceries|Shop List]]\nLine 4\nLine 5",
            colorArgb = 0xFF336699.toInt(),
        )
        val normalPreview = formatWidgetNotePreview(normalNote, maskedLabel, untitledLabel, maxLines = 4, maxChars = 180)
        assertEquals(untitledLabel, normalPreview.first)
        assertTrue(normalPreview.second.contains("Heading"))
        assertTrue(normalPreview.second.contains("[ ] Buy milk"))
        assertTrue(normalPreview.second.contains("Shop List"))
        assertFalse(normalPreview.second.contains("Line 5"))
        assertNotEquals(
            COLOR_WIDGET_SURFACE_DEFAULT,
            blendSubtleStickyTint(
                baseColorArgb = COLOR_WIDGET_SURFACE_DEFAULT,
                noteColorArgb = normalNote.colorArgb,
                isLocked = false,
                hasEncryptedPayload = false,
            ),
        )

        assertEquals("pharos://notes/open?id=42", buildNoteOpenUri(42L))
        for (invalidId in listOf(0L, -1L, Long.MIN_VALUE)) {
            try {
                buildNoteOpenUri(invalidId)
                fail("Expected IllegalArgumentException for noteId=$invalidId")
            } catch (_: IllegalArgumentException) {
                // Expected
            }
        }

        assertEquals("pharos://notes/new?mode=note", buildQuickCreateUri("note"))
        assertEquals("pharos://notes/new?mode=checklist", buildQuickCreateUri("checklist"))
        assertEquals("pharos://notes/new?mode=checklist", buildQuickCreateUri("  CHECKLIST "))
        assertEquals("pharos://notes/new?mode=note", buildQuickCreateUri("unexpected"))
    }

    // --- AndroidManifest.xml Static Guard ---

    @Test
    fun androidManifest_declaresReminderAndWidgetComponentsWithoutForbiddenPermissions() {
        val manifestFile = resolveExistingFile(
            "src/main/AndroidManifest.xml",
            "app-notes/src/main/AndroidManifest.xml",
        )
        val doc = parseXml(manifestFile)

        val permissions = collectUsesPermissions(doc)
        assertFalse("USE_EXACT_ALARM is strictly forbidden", "android.permission.USE_EXACT_ALARM" in permissions)
        assertFalse("INTERNET is strictly forbidden", "android.permission.INTERNET" in permissions)
        assertFalse(
            "MANAGE_EXTERNAL_STORAGE is strictly forbidden",
            "android.permission.MANAGE_EXTERNAL_STORAGE" in permissions,
        )

        assertTrue("Missing SCHEDULE_EXACT_ALARM", "android.permission.SCHEDULE_EXACT_ALARM" in permissions)
        assertTrue("Missing POST_NOTIFICATIONS", "android.permission.POST_NOTIFICATIONS" in permissions)
        assertTrue("Missing RECEIVE_BOOT_COMPLETED", "android.permission.RECEIVE_BOOT_COMPLETED" in permissions)

        val configActivity = findComponent(doc, "activity", ".widget.StickyNoteWidgetConfigActivity")
        assertNotNull("Missing StickyNoteWidgetConfigActivity", configActivity)
        assertEquals("true", configActivity?.getAttributeNS(ANDROID_NS, "exported"))
        assertTrue(
            "StickyNoteWidgetConfigActivity must handle APPWIDGET_CONFIGURE",
            hasIntentAction(configActivity!!, "android.appwidget.action.APPWIDGET_CONFIGURE"),
        )

        val reminderReceiver = findComponent(doc, "receiver", ".reminder.NoteReminderReceiver")
        assertNotNull("Missing NoteReminderReceiver", reminderReceiver)
        assertEquals("false", reminderReceiver?.getAttributeNS(ANDROID_NS, "exported"))

        val bootReceiver = findComponent(doc, "receiver", ".reminder.NoteBootReceiver")
        assertNotNull("Missing NoteBootReceiver", bootReceiver)
        assertEquals("false", bootReceiver?.getAttributeNS(ANDROID_NS, "exported"))
        assertTrue(
            "NoteBootReceiver must listen for BOOT_COMPLETED",
            hasIntentAction(bootReceiver!!, "android.intent.action.BOOT_COMPLETED"),
        )

        val stickyWidget = findComponent(doc, "receiver", ".widget.StickyNoteWidgetProvider")
        assertNotNull("Missing StickyNoteWidgetProvider", stickyWidget)
        assertEquals("true", stickyWidget?.getAttributeNS(ANDROID_NS, "exported"))
        assertTrue(
            "StickyNoteWidgetProvider must handle APPWIDGET_UPDATE",
            hasIntentAction(stickyWidget!!, "android.appwidget.action.APPWIDGET_UPDATE"),
        )

        val pinnedWidget = findComponent(doc, "receiver", ".widget.PinnedNotesWidgetProvider")
        assertNotNull("Missing PinnedNotesWidgetProvider", pinnedWidget)
        assertEquals("true", pinnedWidget?.getAttributeNS(ANDROID_NS, "exported"))
        assertTrue(
            "PinnedNotesWidgetProvider must handle APPWIDGET_UPDATE",
            hasIntentAction(pinnedWidget!!, "android.appwidget.action.APPWIDGET_UPDATE"),
        )
    }

    // --- NotesViewModel.exportNoteToUri Static Guard (W14 #218 fix) ---

    @Test
    fun notesViewModelExportNoteToUri_passesDecryptedContentPlaintextToAllFourExporters() {
        val viewModelText = resolveExistingFile(
            "src/main/java/team/pharos/notes/ui/NotesViewModel.kt",
            "app-notes/src/main/java/team/pharos/notes/ui/NotesViewModel.kt",
        ).readText(Charsets.UTF_8)

        val startIdx = viewModelText.indexOf("fun exportNoteToUri(")
        assertTrue("exportNoteToUri function not found in NotesViewModel.kt", startIdx >= 0)
        val nextFunIdx = viewModelText.indexOf("\n    fun ", startIdx + 1)
        val exportBody = if (nextFunIdx > startIdx) {
            viewModelText.substring(startIdx, nextFunIdx)
        } else {
            viewModelText.substring(startIdx)
        }

        assertTrue(
            "exportMarkdown must pass decryptedContent = plaintext",
            Regex("""NoteExportEngine\.exportMarkdown\(\s*exportNote\s*,\s*decryptedContent\s*=\s*plaintext\s*\)""")
                .containsMatchIn(exportBody),
        )
        assertTrue(
            "exportPlainText must pass decryptedContent = plaintext",
            Regex("""NoteExportEngine\.exportPlainText\(\s*exportNote\s*,\s*decryptedContent\s*=\s*plaintext\s*\)""")
                .containsMatchIn(exportBody),
        )
        assertTrue(
            "exportHtml must pass decryptedContent = plaintext",
            Regex("""NoteExportEngine\.exportHtml\(\s*exportNote\s*,\s*decryptedContent\s*=\s*plaintext\s*\)""")
                .containsMatchIn(exportBody),
        )
        assertTrue(
            "writeNotePdf must pass decryptedContent = plaintext",
            Regex("""NotePdfExporter\.writeNotePdf\(\s*exportNote\s*,\s*output\s*,\s*decryptedContent\s*=\s*plaintext\s*\)""")
                .containsMatchIn(exportBody),
        )
    }

    // --- Editor File Ceiling & IdempotentActionGuard Checks ---

    @Test
    fun editorFiles_stayWithin800LocCeilingAndPreserveIdempotentActionGuards() {
        val editorScreenFile = resolveExistingFile(
            "src/main/java/team/pharos/notes/ui/NoteEditorScreen.kt",
            "app-notes/src/main/java/team/pharos/notes/ui/NoteEditorScreen.kt",
        )
        val editorDialogsFile = resolveExistingFile(
            "src/main/java/team/pharos/notes/ui/NoteEditorDialogs.kt",
            "app-notes/src/main/java/team/pharos/notes/ui/NoteEditorDialogs.kt",
        )
        val editorChromeFile = resolveExistingFile(
            "src/main/java/team/pharos/notes/ui/NoteEditorChrome.kt",
            "app-notes/src/main/java/team/pharos/notes/ui/NoteEditorChrome.kt",
        )
        val reminderDialogFile = resolveExistingFile(
            "src/main/java/team/pharos/notes/ui/NoteReminderDialog.kt",
            "app-notes/src/main/java/team/pharos/notes/ui/NoteReminderDialog.kt",
        )

        val editorScreenLines = editorScreenFile.readLines(Charsets.UTF_8).size
        val editorDialogsLines = editorDialogsFile.readLines(Charsets.UTF_8).size
        val editorChromeLines = editorChromeFile.readLines(Charsets.UTF_8).size
        val reminderDialogLines = reminderDialogFile.readLines(Charsets.UTF_8).size

        assertTrue("NoteEditorScreen.kt exceeds 800 LOC ($editorScreenLines)", editorScreenLines <= 800)
        assertTrue("NoteEditorDialogs.kt exceeds 800 LOC ($editorDialogsLines)", editorDialogsLines <= 800)
        assertTrue("NoteEditorChrome.kt exceeds 800 LOC ($editorChromeLines)", editorChromeLines <= 800)
        assertTrue("NoteReminderDialog.kt exceeds 800 LOC ($reminderDialogLines)", reminderDialogLines <= 800)

        val editorText = editorScreenFile.readText(Charsets.UTF_8)
        assertTrue("NoteEditorScreen.kt must retain IdempotentActionGuard()", editorText.contains("IdempotentActionGuard()"))
        assertTrue("NoteEditorScreen.kt must retain saveActionGuard", editorText.contains("saveActionGuard"))
        assertTrue("NoteEditorScreen.kt must retain pinActionGuard", editorText.contains("pinActionGuard"))
        assertTrue("NoteEditorScreen.kt must retain SAVE_DEBOUNCE_MS", editorText.contains("SAVE_DEBOUNCE_MS"))
        assertTrue("NoteEditorScreen.kt must retain lastManualSaveElapsedMs", editorText.contains("lastManualSaveElapsedMs"))
        assertTrue(
            "NoteEditorScreen.kt must retain locked-note unsaved guard",
            Regex("""if\s*\(\s*isLocked\s*&&\s*!hasExistingNote\s*\)\s*return\s+false""").containsMatchIn(editorText),
        )
    }

    // --- Helpers ---

    private fun containsEmoji(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val isEmojiRange = cp in 0x1F000..0x1FAFF ||
                cp in 0x2600..0x27BF ||
                cp == 0xFE0F ||
                cp == 0x200D
            if (isEmojiRange) return true
            i += Character.charCount(cp)
        }
        return false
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

    private fun findComponent(document: Document, tagName: String, expectedSuffix: String): Element? {
        val nodes = document.getElementsByTagName(tagName)
        for (i in 0 until nodes.length) {
            val element = nodes.item(i) as? Element ?: continue
            val name = element.getAttributeNS(ANDROID_NS, "name")
            if (name == expectedSuffix || name.endsWith(expectedSuffix)) {
                return element
            }
        }
        return null
    }

    private fun hasIntentAction(component: Element, actionName: String): Boolean {
        val actions = component.getElementsByTagName("action")
        for (i in 0 until actions.length) {
            val element = actions.item(i) as? Element ?: continue
            if (element.getAttributeNS(ANDROID_NS, "name") == actionName) {
                return true
            }
        }
        return false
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
