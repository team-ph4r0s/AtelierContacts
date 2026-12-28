package team.pharos.messages

import java.io.File
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.messages.data.SmsRepository
import team.pharos.messages.receiver.MessagesChangeBus

@OptIn(ExperimentalCoroutinesApi::class)
class SmsLiveUpdateAndContactBatchTest {

    @Test
    fun messagesChangeBus_notifyChangedDeliversTimestampWithoutBlocking() = runTest {
        val beforeEmit = System.currentTimeMillis()
        val deferred = async(UnconfinedTestDispatcher(testScheduler)) {
            MessagesChangeBus.changes.first()
        }

        MessagesChangeBus.notifyChanged()

        val received = deferred.await()
        val afterEmit = System.currentTimeMillis()
        assertTrue(
            "Expected timestamp >= $beforeEmit, got $received",
            received >= beforeEmit,
        )
        assertTrue(
            "Expected timestamp <= $afterEmit, got $received",
            received <= afterEmit,
        )
    }

    @Test
    fun messagesChangeBus_handlesRapidBurstAndMultipleCollectorsWithoutBlocking() = runTest {
        // Burst without active collectors must never block or throw.
        repeat(64) {
            MessagesChangeBus.notifyChanged()
        }

        val collectorA = async(UnconfinedTestDispatcher(testScheduler)) {
            MessagesChangeBus.changes.take(3).toList()
        }
        val collectorB = async(UnconfinedTestDispatcher(testScheduler)) {
            MessagesChangeBus.changes.take(3).toList()
        }

        repeat(3) {
            MessagesChangeBus.notifyChanged()
        }

        val receivedA = collectorA.await()
        val receivedB = collectorB.await()
        assertEquals(3, receivedA.size)
        assertEquals(3, receivedB.size)
        assertEquals(receivedA, receivedB)
        assertTrue(receivedA.all { it > 0L })
        assertTrue(receivedA[0] <= receivedA[1] && receivedA[1] <= receivedA[2])
    }

    @Test
    fun canonicalContactBatchLookup_matchesAcrossRuAndInternationalFormats() {
        val phoneBookEntries = listOf(
            "8 (999) 123-45-67" to "Елена Соколова",
            "+7 495 500-55-50" to "Офис Москва",
            "+1 (415) 555-0199" to "Alex Rivera",
            "89990001122" to "   ",
        )

        val indexedByCanonicalKey = LinkedHashMap<String, String>()
        for ((number, displayName) in phoneBookEntries) {
            val cleanName = displayName.trim()
            if (cleanName.isEmpty()) continue
            val key = SmsRepository.canonicalAddressKey(number)
            if (key.isNotEmpty() && key !in indexedByCanonicalKey) {
                indexedByCanonicalKey[key] = cleanName
            }
        }

        val incomingAddresses = listOf(
            "+79991234567",
            "89991234567",
            "9991234567",
            "\u202A+7 (999) 123-45-67\u202C",
        )
        for (address in incomingAddresses) {
            val key = SmsRepository.canonicalAddressKey(address)
            assertEquals("Елена Соколова", indexedByCanonicalKey[key])
        }

        assertEquals(
            "Офис Москва",
            indexedByCanonicalKey[SmsRepository.canonicalAddressKey("84955005550")],
        )
        assertEquals(
            "Alex Rivera",
            indexedByCanonicalKey[SmsRepository.canonicalAddressKey("+14155550199")],
        )
        assertNull(indexedByCanonicalKey[SmsRepository.canonicalAddressKey("+79990001122")])
        assertNull(indexedByCanonicalKey[SmsRepository.canonicalAddressKey("T-Bank")])
    }

    @Test
    fun formatDisplayAddress_handlesRuInternationalShortCodesAlphanumericAndBlankInputs() {
        assertEquals("+7 (999) 123-45-67", SmsRepository.formatDisplayAddress("+79991234567"))
        assertEquals("+7 (999) 123-45-67", SmsRepository.formatDisplayAddress("89991234567"))
        assertEquals("+7 (999) 123-45-67", SmsRepository.formatDisplayAddress("9991234567"))
        assertEquals("+1 (415) 555-0199", SmsRepository.formatDisplayAddress("+14155550199"))
        assertEquals("T-Bank", SmsRepository.formatDisplayAddress("T-Bank"))
        assertEquals("Sberbank", SmsRepository.formatDisplayAddress("  Sberbank\u200B  "))
        assertEquals("900", SmsRepository.formatDisplayAddress("900"))
        assertEquals("", SmsRepository.formatDisplayAddress(""))
        assertEquals("", SmsRepository.formatDisplayAddress(" \t\n "))

        val nonBlankInputs = listOf(
            "+79991234567",
            "89991234567",
            "9991234567",
            "T-Bank",
            "MTS",
            "900",
            "+442079460958",
        )
        for (input in nonBlankInputs) {
            val formatted = SmsRepository.formatDisplayAddress(input)
            assertTrue("Expected non-blank display address for '$input'", formatted.isNotBlank())
        }
    }

    @Test
    fun liveUpdateAndBatchContracts_areWiredAcrossReceiversRepositoryAndViewModel() {
        val smsReceiver = readSource("receiver/SmsDeliverReceiver.kt")
        assertTrue(
            "SmsDeliverReceiver must store current receive time in Telephony.Sms.DATE",
            smsReceiver.contains("put(Telephony.Sms.DATE, receivedAtMillis)") ||
                smsReceiver.contains("put(Telephony.Sms.DATE, System.currentTimeMillis())"),
        )
        assertTrue(
            "SmsDeliverReceiver must preserve SMSC timestamp in Telephony.Sms.DATE_SENT",
            smsReceiver.contains("put(Telephony.Sms.DATE_SENT, message.timestampMillis)"),
        )
        assertTrue(
            "SmsDeliverReceiver must emit on MessagesChangeBus",
            smsReceiver.contains("MessagesChangeBus.notifyChanged()"),
        )
        assertTrue(
            "SmsDeliverReceiver must call contentResolver.notifyChange for Telephony.Sms.CONTENT_URI",
            smsReceiver.contains("notifyChange(Telephony.Sms.CONTENT_URI"),
        )

        val mmsReceiver = readSource("receiver/MmsDeliverReceiver.kt")
        assertTrue(
            "MmsDeliverReceiver must emit on MessagesChangeBus",
            mmsReceiver.contains("MessagesChangeBus.notifyChanged()"),
        )

        val repository = readSource("data/SmsRepository.kt")
        assertTrue(
            "SmsRepository must query conversations?simple=true",
            repository.contains("content://mms-sms/conversations?simple=true"),
        )
        assertTrue(
            "SmsRepository must batch-query canonical-addresses",
            repository.contains("content://mms-sms/canonical-addresses"),
        )
        assertTrue(
            "SmsRepository must batch-query ContactsContract.CommonDataKinds.Phone.CONTENT_URI",
            repository.contains("ContactsContract.CommonDataKinds.Phone.CONTENT_URI"),
        )
        assertNotNull(
            "SmsRepository must declare resolveContactNamesBatch",
            Regex("""suspend\s+fun\s+resolveContactNamesBatch\s*\(""").find(repository),
        )
        assertNotNull(
            "SmsRepository must declare loadMessagesForThreads",
            Regex("""suspend\s+fun\s+loadMessagesForThreads\s*\(""").find(repository),
        )
        assertNotNull(
            "SmsRepository must declare markThreadsRead",
            Regex("""suspend\s+fun\s+markThreadsRead\s*\(""").find(repository),
        )
        assertNotNull(
            "SmsRepository must declare deleteThreads",
            Regex("""suspend\s+fun\s+deleteThreads\s*\(""").find(repository),
        )

        val viewModel = readSource("ui/MessagesViewModel.kt")
        assertTrue(
            "MessagesViewModel must observe content://mms-sms/",
            viewModel.contains("content://mms-sms/"),
        )
        assertTrue(
            "MessagesViewModel must observe Telephony.Sms.CONTENT_URI",
            viewModel.contains("Telephony.Sms.CONTENT_URI"),
        )
        assertTrue(
            "MessagesViewModel must observe ContactsContract.Contacts.CONTENT_URI",
            viewModel.contains("ContactsContract.Contacts.CONTENT_URI"),
        )
        assertTrue(
            "MessagesViewModel must collect MessagesChangeBus.changes",
            viewModel.contains("MessagesChangeBus.changes.collect"),
        )
        assertTrue(
            "MessagesViewModel must unregister ContentObservers in onCleared",
            viewModel.contains("unregisterContentObserver"),
        )
        assertTrue(
            "MessagesViewModel must call mergeDuplicateThreads",
            viewModel.contains("mergeDuplicateThreads("),
        )
        assertTrue(
            "MessagesViewModel must call resolveContactNamesBatch",
            viewModel.contains("resolveContactNamesBatch("),
        )
        assertFalse(
            "MessagesViewModel must never cache empty-string misses in contactNameCache",
            Regex("contactNameCache\\[[^\\]]+\\]\\s*=\\s*\"\"").containsMatchIn(viewModel),
        )
    }

    private fun readSource(relativeUnderPackage: String): String {
        val candidates = listOf(
            File("src/main/java/team/pharos/messages/$relativeUnderPackage"),
            File("app-messages/src/main/java/team/pharos/messages/$relativeUnderPackage"),
        )
        val file = candidates.firstOrNull(File::isFile)
            ?: error("Source file not found: ${candidates.joinToString()}")
        return file.readText(StandardCharsets.UTF_8)
    }
}
