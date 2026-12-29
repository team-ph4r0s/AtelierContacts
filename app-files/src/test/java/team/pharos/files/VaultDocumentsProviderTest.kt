package team.pharos.files

import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Base64
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import team.pharos.design.components.PharosGuideSection
import team.pharos.files.ui.HELP_TECHNICAL_DETAILS_SECTION_ID
import team.pharos.files.ui.buildEnglishFilesGuideSections
import team.pharos.files.ui.buildRussianFilesGuideSections
import team.pharos.files.vault.PharosVaultDocumentsProvider
import team.pharos.files.vault.VaultDocumentIdCodec
import team.pharos.files.vault.VaultDocumentRef

class VaultDocumentsProviderTest {

    @Test
    fun codec_roundTripsRootDirectoryAndFileNodes() {
        val rootId = VaultDocumentIdCodec.encodeRoot("vault-primary-01")
        assertEquals("r:vault-primary-01", rootId)
        assertEquals(
            VaultDocumentRef.Root(vaultId = "vault-primary-01"),
            VaultDocumentIdCodec.decode(rootId)
        )

        val rootDirId = VaultDocumentIdCodec.encodeDirectory(
            vaultId = "vault-primary-01",
            dirId = "dir-alpha-1",
            parentDirId = "",
            name = "Documents"
        )
        assertTrue("Encoded directory id must use 'd:' prefix", rootDirId.startsWith("d:vault-primary-01:dir-alpha-1::"))
        assertEquals(
            VaultDocumentRef.Directory(
                vaultId = "vault-primary-01",
                dirId = "dir-alpha-1",
                parentDirId = "",
                name = "Documents"
            ),
            VaultDocumentIdCodec.decode(rootDirId)
        )

        val nestedDirId = VaultDocumentIdCodec.encodeDirectory(
            vaultId = "vault-primary-01",
            dirId = "dir-beta-2",
            parentDirId = "dir-alpha-1",
            name = "Invoices 2026"
        )
        assertEquals(
            VaultDocumentRef.Directory(
                vaultId = "vault-primary-01",
                dirId = "dir-beta-2",
                parentDirId = "dir-alpha-1",
                name = "Invoices 2026"
            ),
            VaultDocumentIdCodec.decode(nestedDirId)
        )

        val rootFileId = VaultDocumentIdCodec.encodeFile(
            vaultId = "vault-primary-01",
            parentDirId = "",
            name = "readme.txt"
        )
        assertTrue("Encoded file id must use 'f:' prefix", rootFileId.startsWith("f:vault-primary-01::"))
        assertEquals(
            VaultDocumentRef.FileNode(
                vaultId = "vault-primary-01",
                parentDirId = "",
                name = "readme.txt"
            ),
            VaultDocumentIdCodec.decode(rootFileId)
        )

        val nestedFileId = VaultDocumentIdCodec.encodeFile(
            vaultId = "vault-primary-01",
            parentDirId = "dir-beta-2",
            name = "report.pdf"
        )
        assertEquals(
            VaultDocumentRef.FileNode(
                vaultId = "vault-primary-01",
                parentDirId = "dir-beta-2",
                name = "report.pdf"
            ),
            VaultDocumentIdCodec.decode(nestedFileId)
        )
    }

    @Test
    fun codec_roundTripsCyrillicUnicodeSpacesPunctuationAndMaxUtf8Boundary() {
        val trickyNames = listOf(
            "Отчёт 2026 (финал) — копия №1.pdf",
            "Папка с пробелами и знаками! #1 [версия 2]",
            "日本語ファイル_テスト.txt",
            "don't_panic +100% (a=b; c,d@e) ~draft.docx",
            " leading and trailing spaces ",
            ".gitignore",
            "..double-dot-prefix",
            "file.with...dots",
            "colon:is:encoded:safely:inside:b64.txt",
            "pipe|is|encoded|safely.bin"
        )

        for (name in trickyNames) {
            val encodedFile = VaultDocumentIdCodec.encodeFile("v_cyrillic-1", "dir_42", name)
            assertFalse("Encoded id must never contain Base64 padding '='", encodedFile.contains('='))
            assertEquals(
                "FileNode round-trip failed for '$name'",
                VaultDocumentRef.FileNode("v_cyrillic-1", "dir_42", name),
                VaultDocumentIdCodec.decode(encodedFile)
            )

            val encodedDir = VaultDocumentIdCodec.encodeDirectory("v_cyrillic-1", "dir_child", "dir_42", name)
            assertFalse("Encoded dir id must never contain Base64 padding '='", encodedDir.contains('='))
            assertEquals(
                "Directory round-trip failed for '$name'",
                VaultDocumentRef.Directory("v_cyrillic-1", "dir_child", "dir_42", name),
                VaultDocumentIdCodec.decode(encodedDir)
            )
        }

        // Exact 255-byte UTF-8 boundary (ASCII and multibyte Cyrillic) must pass; 256 bytes must fail.
        val exactAscii255 = "a".repeat(255)
        assertEquals(
            exactAscii255,
            (VaultDocumentIdCodec.decode(VaultDocumentIdCodec.encodeFile("v1", "", exactAscii255)) as VaultDocumentRef.FileNode).name
        )
        assertThrowsIllegalArgument("256-byte ASCII name") {
            VaultDocumentIdCodec.encodeFile("v1", "", "a".repeat(256))
        }

        // Each Cyrillic 'Я' is 2 bytes in UTF-8: 127 * 2 + 1 = 255 bytes.
        val exactCyrillic255 = "Я".repeat(127) + "x"
        assertEquals(255, exactCyrillic255.toByteArray(StandardCharsets.UTF_8).size)
        assertEquals(
            exactCyrillic255,
            (VaultDocumentIdCodec.decode(VaultDocumentIdCodec.encodeFile("v1", "", exactCyrillic255)) as VaultDocumentRef.FileNode).name
        )
        val overCyrillic256 = "Я".repeat(128)
        assertEquals(256, overCyrillic256.toByteArray(StandardCharsets.UTF_8).size)
        assertThrowsIllegalArgument("256-byte Cyrillic name") {
            VaultDocumentIdCodec.encodeFile("v1", "", overCyrillic256)
        }
    }

    @Test
    fun codec_rejectsBlankOversizedAndInvalidDocumentIds() {
        assertEquals(1024, VaultDocumentIdCodec.MAX_DOCUMENT_ID_LENGTH)

        val blankInputs = listOf("", " ", "   ", "\t", "\n", "\r\n")
        for (input in blankInputs) {
            assertThrowsIllegalArgument("blank documentId '$input'") {
                VaultDocumentIdCodec.decode(input)
            }
        }

        val oversizedId = "r:" + "a".repeat(VaultDocumentIdCodec.MAX_DOCUMENT_ID_LENGTH - 1)
        assertEquals(VaultDocumentIdCodec.MAX_DOCUMENT_ID_LENGTH + 1, oversizedId.length)
        assertThrowsIllegalArgument("oversized documentId > 1024") {
            VaultDocumentIdCodec.decode(oversizedId)
        }

        val unknownPrefixes = listOf(
            "x:vault-1",
            "R:vault-1",
            "D:vault-1:dir1::YQ",
            "F:vault-1::YQ",
            "root:vault-1",
            "vault-1",
            ":vault-1"
        )
        for (bad in unknownPrefixes) {
            assertThrowsIllegalArgument("unknown prefix '$bad'") {
                VaultDocumentIdCodec.decode(bad)
            }
        }

        val wrongSegmentCounts = listOf(
            "r:vault-1:extra",
            "f:vault-1",
            "f:vault-1:",
            "f:vault-1::YQ:extra",
            "d:vault-1:dir1:",
            "d:vault-1:dir1::YQ:extra"
        )
        for (bad in wrongSegmentCounts) {
            assertThrowsIllegalArgument("wrong segment count '$bad'") {
                VaultDocumentIdCodec.decode(bad)
            }
        }
    }

    @Test
    fun codec_rejectsForbiddenNamesInEncodeAndCraftedDecode() {
        val forbiddenNames = listOf(
            "",
            "   ",
            "\t\n",
            ".",
            "..",
            "a/b",
            "/leading",
            "trailing/",
            "a\\b",
            "\\leading",
            "trailing\\",
            "null\u0000byte",
            "\u0000"
        )
        val urlEncoder = Base64.getUrlEncoder().withoutPadding()

        for (badName in forbiddenNames) {
            assertThrowsIllegalArgument("encodeFile with forbidden name") {
                VaultDocumentIdCodec.encodeFile("vault-1", "", badName)
            }
            assertThrowsIllegalArgument("encodeDirectory with forbidden name") {
                VaultDocumentIdCodec.encodeDirectory("vault-1", "dir-1", "", badName)
            }
            assertThrowsIllegalArgument("FileNode constructor with forbidden name") {
                VaultDocumentRef.FileNode("vault-1", "", badName)
            }

            if (badName.isNotEmpty()) {
                val craftedB64 = urlEncoder.encodeToString(badName.toByteArray(StandardCharsets.UTF_8))
                assertThrowsIllegalArgument("decode file with crafted forbidden name") {
                    VaultDocumentIdCodec.decode("f:vault-1::$craftedB64")
                }
                assertThrowsIllegalArgument("decode directory with crafted forbidden name") {
                    VaultDocumentIdCodec.decode("d:vault-1:dir-1::$craftedB64")
                }
            }
        }
    }

    @Test
    fun codec_rejectsInvalidVaultIdDirIdAndParentDirId() {
        val validNameB64 = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("ok.txt".toByteArray(StandardCharsets.UTF_8))
        val invalidVaultIds = listOf(
            "",
            "   ",
            ".",
            "..",
            "bad:vault",
            "bad/vault",
            "bad\\vault",
            "bad|vault",
            "bad\u0000vault",
            "bad\nvault",
            "bad\u001Fvault",
            "v".repeat(129)
        )
        for (badVaultId in invalidVaultIds) {
            assertThrowsIllegalArgument("encodeRoot invalid vaultId") {
                VaultDocumentIdCodec.encodeRoot(badVaultId)
            }
            assertThrowsIllegalArgument("encodeFile invalid vaultId") {
                VaultDocumentIdCodec.encodeFile(badVaultId, "", "ok.txt")
            }
            assertThrowsIllegalArgument("encodeDirectory invalid vaultId") {
                VaultDocumentIdCodec.encodeDirectory(badVaultId, "dir-1", "", "ok")
            }
            assertThrowsIllegalArgument("decode root invalid vaultId") {
                VaultDocumentIdCodec.decode("r:$badVaultId")
            }
        }

        // Empty dirId is forbidden for Directory, whereas empty parentDirId represents root.
        assertThrowsIllegalArgument("encodeDirectory empty dirId") {
            VaultDocumentIdCodec.encodeDirectory("vault-1", "", "", "folder")
        }
        assertThrowsIllegalArgument("decode directory empty dirId") {
            VaultDocumentIdCodec.decode("d:vault-1:::$validNameB64")
        }

        val invalidNonEmptyDirIds = listOf(
            "   ",
            ".",
            "..",
            "dir:bad",
            "dir/bad",
            "dir\\bad",
            "dir|bad",
            "dir\u0000bad",
            "dir\tbad",
            "d".repeat(129)
        )
        for (badDirId in invalidNonEmptyDirIds) {
            assertThrowsIllegalArgument("encodeDirectory invalid dirId") {
                VaultDocumentIdCodec.encodeDirectory("vault-1", badDirId, "", "folder")
            }
            assertThrowsIllegalArgument("encodeDirectory invalid parentDirId") {
                VaultDocumentIdCodec.encodeDirectory("vault-1", "dir-ok", badDirId, "folder")
            }
            assertThrowsIllegalArgument("encodeFile invalid parentDirId") {
                VaultDocumentIdCodec.encodeFile("vault-1", badDirId, "ok.txt")
            }
            assertThrowsIllegalArgument("decode file invalid parentDirId") {
                VaultDocumentIdCodec.decode("f:vault-1:$badDirId:$validNameB64")
            }
        }
    }

    @Test
    fun codec_rejectsMalformedNonCanonicalAndInvalidUtf8Base64() {
        val invalidUtf8B64 = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x80.toByte()))
        val over255BytesB64 = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(ByteArray(256) { 'x'.code.toByte() })

        val malformedNameSegments = listOf(
            "",             // empty name segment
            "YQ==",         // padded Base64 (must be unpadded)
            "YWI=",         // padded Base64
            "YR",           // non-canonical trailing bits for single byte 0x61 ('a' -> canonical "YQ")
            "A",            // invalid Base64 length (len % 4 == 1)
            "ab+c",         // standard Base64 '+' instead of URL-safe '-'
            "ab/c",         // standard Base64 '/' instead of URL-safe '_'
            "YWJj!",        // illegal character '!'
            "YW Jj",        // embedded space
            "YW\nJj",       // embedded newline
            invalidUtf8B64, // valid Base64 decoding to malformed UTF-8
            over255BytesB64 // valid Base64 decoding to >255 UTF-8 bytes
        )

        for (badSegment in malformedNameSegments) {
            assertThrowsIllegalArgument("decode file malformed Base64 '$badSegment'") {
                VaultDocumentIdCodec.decode("f:vault-1::$badSegment")
            }
            assertThrowsIllegalArgument("decode directory malformed Base64 '$badSegment'") {
                VaultDocumentIdCodec.decode("d:vault-1:dir-1::$badSegment")
            }
        }
    }

    @Test
    fun shouldExposeChildren_returnsTrueOnlyWhenExposedAndUnlocked() {
        assertTrue(
            "Exposed and unlocked vault must expose children",
            PharosVaultDocumentsProvider.shouldExposeChildren(
                exposeInDocumentsProvider = true,
                isUnlocked = true
            )
        )
        assertFalse(
            "Exposed but locked vault must never expose children",
            PharosVaultDocumentsProvider.shouldExposeChildren(
                exposeInDocumentsProvider = true,
                isUnlocked = false
            )
        )
        assertFalse(
            "Unexposed but unlocked vault must never expose children",
            PharosVaultDocumentsProvider.shouldExposeChildren(
                exposeInDocumentsProvider = false,
                isUnlocked = true
            )
        )
        assertFalse(
            "Unexposed and locked vault must never expose children",
            PharosVaultDocumentsProvider.shouldExposeChildren(
                exposeInDocumentsProvider = false,
                isUnlocked = false
            )
        )
    }

    @Test
    fun mainManifest_registersPharosVaultDocumentsProviderWithManageDocumentsGuard() {
        val manifestFile = resolveExistingFile(
            "src/main/AndroidManifest.xml",
            "app-files/src/main/AndroidManifest.xml"
        )
        val document = parseXml(manifestFile)

        val applications = document.getElementsByTagName("application")
        assertTrue("Missing <application> element in AndroidManifest.xml", applications.length > 0)
        val application = applications.item(0) as Element
        assertEquals("false", application.getAttributeNS(ANDROID_NS, "allowBackup"))
        assertEquals("false", application.getAttributeNS(ANDROID_NS, "usesCleartextTraffic"))

        val providers = application.getElementsByTagName("provider")
        var vaultProvider: Element? = null
        var fileProvider: Element? = null
        for (i in 0 until providers.length) {
            val element = providers.item(i) as? Element ?: continue
            when (element.getAttributeNS(ANDROID_NS, "name")) {
                ".vault.PharosVaultDocumentsProvider" -> vaultProvider = element
                "androidx.core.content.FileProvider" -> fileProvider = element
            }
        }

        assertNotNull(
            "AndroidManifest.xml must register .vault.PharosVaultDocumentsProvider inside <application>",
            vaultProvider
        )
        assertNotNull(
            "AndroidManifest.xml must keep FileProvider intact",
            fileProvider
        )
        assertEquals(
            "FileProvider must remain android:exported=\"false\"",
            "false",
            fileProvider!!.getAttributeNS(ANDROID_NS, "exported")
        )

        val provider = vaultProvider!!
        assertEquals(
            "Vault DocumentsProvider authority mismatch",
            "\${applicationId}.vault.documents",
            provider.getAttributeNS(ANDROID_NS, "authorities")
        )
        assertEquals(
            "Vault DocumentsProvider must set android:exported=\"true\"",
            "true",
            provider.getAttributeNS(ANDROID_NS, "exported")
        )
        assertEquals(
            "Vault DocumentsProvider must set android:grantUriPermissions=\"true\"",
            "true",
            provider.getAttributeNS(ANDROID_NS, "grantUriPermissions")
        )
        assertEquals(
            "Vault DocumentsProvider must require android.permission.MANAGE_DOCUMENTS",
            "android.permission.MANAGE_DOCUMENTS",
            provider.getAttributeNS(ANDROID_NS, "permission")
        )

        val intentFilters = provider.getElementsByTagName("intent-filter")
        var hasDocumentsProviderAction = false
        for (i in 0 until intentFilters.length) {
            val filter = intentFilters.item(i) as? Element ?: continue
            val actions = filter.getElementsByTagName("action")
            for (j in 0 until actions.length) {
                val action = actions.item(j) as? Element ?: continue
                if (action.getAttributeNS(ANDROID_NS, "name") == "android.content.action.DOCUMENTS_PROVIDER") {
                    hasDocumentsProviderAction = true
                }
            }
        }
        assertTrue(
            "PharosVaultDocumentsProvider must declare an <intent-filter> with android.content.action.DOCUMENTS_PROVIDER",
            hasDocumentsProviderAction
        )
    }

    @Test
    fun filesHelpGuidePrimarySections_containZeroDocumentsProviderOrCryptoJargon() {
        val enSections = buildEnglishFilesGuideSections()
        val ruSections = buildRussianFilesGuideSections()

        val enTechnical = enSections.filter { it.id == HELP_TECHNICAL_DETAILS_SECTION_ID }
        val ruTechnical = ruSections.filter { it.id == HELP_TECHNICAL_DETAILS_SECTION_ID }
        assertEquals("Expected exactly one collapsed technical_details section in EN guide", 1, enTechnical.size)
        assertEquals("Expected exactly one collapsed technical_details section in RU guide", 1, ruTechnical.size)
        assertFalse("EN technical_details section must be initially collapsed", enTechnical.single().initiallyExpanded)
        assertFalse("RU technical_details section must be initially collapsed", ruTechnical.single().initiallyExpanded)

        val primaryEn = enSections.filterNot { it.id == HELP_TECHNICAL_DETAILS_SECTION_ID }
        val primaryRu = ruSections.filterNot { it.id == HELP_TECHNICAL_DETAILS_SECTION_ID }
        assertTrue("Primary EN guide sections must not be empty", primaryEn.isNotEmpty())
        assertTrue("Primary RU guide sections must not be empty", primaryRu.isNotEmpty())

        val bannedPrimaryTokens = listOf(
            "DocumentsProvider",
            "PHRK02",
            "MANAGE_DOCUMENTS",
            "AEAD",
            "EtM",
            "SIV",
            "HKDF",
            "рабочей области"
        )

        val offenders = mutableListOf<String>()
        checkSectionsForBannedTokens("EN", primaryEn, bannedPrimaryTokens, offenders)
        checkSectionsForBannedTokens("RU", primaryRu, bannedPrimaryTokens, offenders)

        // Also guard the primary source slice of FilesHelpGuideScreen.kt directly before technicalDetailsSectionEn().
        val helpGuideSource = resolveExistingFile(
            "src/main/java/team/pharos/files/ui/FilesHelpGuideScreen.kt",
            "app-files/src/main/java/team/pharos/files/ui/FilesHelpGuideScreen.kt"
        ).readText(Charsets.UTF_8)
        val techMarkerIndex = helpGuideSource.indexOf("private fun technicalDetailsSectionEn()")
        assertTrue(
            "Expected technicalDetailsSectionEn() boundary in FilesHelpGuideScreen.kt",
            techMarkerIndex > 0
        )
        val primarySourceSlice = helpGuideSource.substring(0, techMarkerIndex)
        for (token in listOf("DocumentsProvider", "PHRK02", "MANAGE_DOCUMENTS")) {
            val regex = Regex("""\b${Regex.escape(token)}\b""", RegexOption.IGNORE_CASE)
            if (regex.containsMatchIn(primarySourceSlice)) {
                offenders.add("FilesHelpGuideScreen.kt primary source contains '$token'")
            }
        }

        assertTrue(
            "Found banned technical jargon in primary FilesHelpGuideScreen sections: $offenders",
            offenders.isEmpty()
        )

        val enPrimaryText = primaryEn.joinToString("\n") { collectSectionText(it) }
        val ruPrimaryText = primaryRu.joinToString("\n") { collectSectionText(it) }
        assertTrue(
            "EN primary help guide should document the 'Show in system file picker' toggle",
            enPrimaryText.contains("Show in system file picker", ignoreCase = true)
        )
        assertTrue(
            "RU primary help guide should document the 'Показывать в системном выборе файлов' toggle",
            ruPrimaryText.contains("Показывать в системном выборе файлов", ignoreCase = true)
        )
    }

    private fun checkSectionsForBannedTokens(
        localeLabel: String,
        sections: List<PharosGuideSection>,
        bannedTokens: List<String>,
        offenders: MutableList<String>
    ) {
        for (section in sections) {
            val text = collectSectionText(section)
            for (token in bannedTokens) {
                val pattern = if (token.all { it.isLetterOrDigit() || it == '_' }) {
                    Regex("""\b${Regex.escape(token)}\b""", RegexOption.IGNORE_CASE)
                } else {
                    Regex(Regex.escape(token), RegexOption.IGNORE_CASE)
                }
                if (pattern.containsMatchIn(text)) {
                    offenders.add("$localeLabel:${section.id} contains '$token'")
                }
            }
        }
    }

    private fun collectSectionText(section: PharosGuideSection): String = buildString {
        appendLine(section.title)
        section.summary?.let { appendLine(it) }
        for (item in section.items) {
            appendLine(item.title)
            appendLine(item.body)
            item.keywords.forEach { appendLine(it) }
            item.callout?.let { callout ->
                callout.title?.let { appendLine(it) }
                appendLine(callout.body)
            }
            item.table?.let { table ->
                table.headers.forEach { appendLine(it) }
                table.rows.forEach { row -> row.forEach { appendLine(it) } }
                table.caption?.let { appendLine(it) }
            }
            item.codeExamples.forEach { example ->
                example.label?.let { appendLine(it) }
                appendLine(example.code)
                example.caption?.let { appendLine(it) }
            }
        }
    }

    private fun assertThrowsIllegalArgument(label: String, block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException for $label")
        } catch (_: IllegalArgumentException) {
            // Expected for invalid codec input.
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
