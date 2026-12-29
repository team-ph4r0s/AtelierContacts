package team.pharos.files

import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import team.pharos.files.core.FileTransferQueue
import team.pharos.files.core.FileTransferTask
import team.pharos.files.core.TransferKind
import team.pharos.files.core.TransferStatus
import team.pharos.files.data.FilesTrashManager
import team.pharos.files.ui.MAX_QUICK_PREVIEW_IMAGE_DIM_PX
import team.pharos.files.ui.MAX_QUICK_PREVIEW_TEXT_BYTES
import team.pharos.files.ui.QuickPreviewKind
import team.pharos.files.ui.classifyQuickPreviewKind
import team.pharos.files.ui.readBoundedPreviewText

@OptIn(ExperimentalCoroutinesApi::class)
class FilesTrashAndQueueTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    // -------------------------------------------------------------------------
    // FilesTrashManager tests
    // -------------------------------------------------------------------------

    @Test
    fun trashMovesFileAndDirectoryAndListsNewestFirst() {
        val root = tempFolder.newFolder("storage").canonicalFile
        val trashDir = File(tempFolder.root, ".pharos_trash")
        val manager = FilesTrashManager(trashDir)

        val docsDir = File(root, "Documents").apply { mkdirs() }
        val firstFile = File(docsDir, "report.txt").apply { writeText("first payload", Charsets.UTF_8) }
        val folder = File(root, "Project").apply { mkdirs() }
        val nestedDir = File(folder, "вложенная").apply { mkdirs() }
        val nestedFile = File(nestedDir, "заметка.txt").apply { writeText("Привет из папки", Charsets.UTF_8) }
        val expectedFolderSize = nestedFile.length()

        val t1 = 1_700_000_000_000L
        val t2 = t1 + 5_000L

        val fileEntry = manager.moveToTrash(firstFile, listOf(root), nowMillis = t1)
        val dirEntry = manager.moveToTrash(folder, listOf(root), nowMillis = t2)

        assertFalse("Original file must be moved out of workspace", firstFile.exists())
        assertFalse("Original folder must be moved out of workspace", folder.exists())

        assertFalse(fileEntry.isDirectory)
        assertEquals("report.txt", fileEntry.originalName)
        assertEquals(firstFile.canonicalPath, fileEntry.originalPath)
        assertEquals(t1, fileEntry.trashedAtMillis)
        assertEquals(t1 + FilesTrashManager.DEFAULT_RETENTION_MILLIS, fileEntry.expiresAtMillis)
        assertEquals("first payload".toByteArray(Charsets.UTF_8).size.toLong(), fileEntry.sizeBytes)
        assertEquals(root.path, fileEntry.rootPath)

        assertTrue(dirEntry.isDirectory)
        assertEquals("Project", dirEntry.originalName)
        assertEquals(expectedFolderSize, dirEntry.sizeBytes)
        assertEquals(t2, dirEntry.trashedAtMillis)

        val listed = manager.listTrash(nowMillis = t2)
        assertEquals(2, listed.size)
        assertEquals(dirEntry.id, listed[0].id)
        assertEquals(fileEntry.id, listed[1].id)

        val fallbackDir = File(root, "Restored")
        val restoredFolder = manager.restoreFromTrash(dirEntry.id, listOf(root), fallbackDir)
        assertEquals(folder.canonicalFile, restoredFolder)
        assertTrue(restoredFolder.isDirectory)
        assertEquals(
            "Привет из папки",
            File(restoredFolder, "вложенная/заметка.txt").readText(Charsets.UTF_8)
        )
        assertEquals(1, manager.listTrash().size)
    }

    @Test
    fun trashRestoresToOriginalParentAndAutoRenamesOnCollision() {
        val root = tempFolder.newFolder("restore_collision").canonicalFile
        val trashDir = File(tempFolder.root, ".trash_collision")
        val fallbackDir = File(root, "Fallback")
        val manager = FilesTrashManager(trashDir)

        val notesDir = File(root, "Notes").apply { mkdirs() }
        val file = File(notesDir, "file.txt").apply { writeText("v1", Charsets.UTF_8) }
        val entry1 = manager.moveToTrash(file, listOf(root), nowMillis = 10_000L)

        // Restore directly to original parent when no collision exists.
        val restoredDirect = manager.restoreFromTrash(entry1.id, listOf(root), fallbackDir)
        assertEquals(File(notesDir, "file.txt").canonicalFile, restoredDirect)
        assertEquals("v1", restoredDirect.readText(Charsets.UTF_8))
        assertTrue(manager.listTrash().isEmpty())

        // Trash again, recreate conflicting file.txt, and verify collision auto-rename -> file (1).txt.
        val entry2 = manager.moveToTrash(restoredDirect, listOf(root), nowMillis = 20_000L)
        File(notesDir, "file.txt").writeText("current", Charsets.UTF_8)

        val restoredFirstCollision = manager.restoreFromTrash(entry2.id, listOf(root), fallbackDir)
        assertEquals("file (1).txt", restoredFirstCollision.name)
        assertEquals(notesDir, restoredFirstCollision.parentFile)
        assertEquals("v1", restoredFirstCollision.readText(Charsets.UTF_8))
        assertEquals("current", File(notesDir, "file.txt").readText(Charsets.UTF_8))

        // Trash another file named file.txt while file.txt and file (1).txt both exist -> file (2).txt.
        val replacement = File(notesDir, "file.txt")
        val entry3 = manager.moveToTrash(replacement, listOf(root), nowMillis = 30_000L)
        File(notesDir, "file.txt").writeText("newest", Charsets.UTF_8)

        val restoredSecondCollision = manager.restoreFromTrash(entry3.id, listOf(root), fallbackDir)
        assertEquals("file (2).txt", restoredSecondCollision.name)
        assertEquals("current", restoredSecondCollision.readText(Charsets.UTF_8))
    }

    @Test
    fun trashRestoresDirectoryCollisionAutoRename() {
        val root = tempFolder.newFolder("dir_collision").canonicalFile
        val trashDir = File(tempFolder.root, ".trash_dir_collision")
        val fallbackDir = File(root, "Fallback")
        val manager = FilesTrashManager(trashDir)

        val album = File(root, "Album").apply { mkdirs() }
        File(album, "old.txt").writeText("from-trash", Charsets.UTF_8)
        val entry = manager.moveToTrash(album, listOf(root), nowMillis = 1_000L)

        // Recreate a new directory with the same name before restoring.
        File(root, "Album").apply {
            mkdirs()
            File(this, "keep.txt").writeText("existing", Charsets.UTF_8)
        }

        val restored = manager.restoreFromTrash(entry.id, listOf(root), fallbackDir)
        assertEquals("Album (1)", restored.name)
        assertTrue(restored.isDirectory)
        assertEquals("from-trash", File(restored, "old.txt").readText(Charsets.UTF_8))
        assertEquals("existing", File(root, "Album/keep.txt").readText(Charsets.UTF_8))
    }

    @Test
    fun trashRestoresToFallbackDirWhenOriginalParentUnavailableOrRemoved() {
        val primaryRoot = tempFolder.newFolder("primary_root").canonicalFile
        val secondaryRoot = tempFolder.newFolder("secondary_root").canonicalFile
        val trashDir = File(tempFolder.root, ".trash_fallback")
        val fallbackDir = File(secondaryRoot, "Recovered")
        val manager = FilesTrashManager(trashDir)

        // Case 1: Original parent directory deleted AND its owning root is no longer mounted/allowed.
        val ephemeralDir = File(primaryRoot, "Ephemeral/Sub").apply { mkdirs() }
        val orphanedFile = File(ephemeralDir, "photo.jpg").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val orphanedEntry = manager.moveToTrash(orphanedFile, listOf(primaryRoot, secondaryRoot), nowMillis = 5_000L)
        ephemeralDir.delete()
        File(primaryRoot, "Ephemeral").delete()

        val restoredToFallback = manager.restoreFromTrash(
            id = orphanedEntry.id,
            allowedRoots = listOf(secondaryRoot),
            fallbackRestoreDir = fallbackDir
        )
        assertEquals(fallbackDir.canonicalFile, restoredToFallback.parentFile)
        assertEquals("photo.jpg", restoredToFallback.name)
        assertTrue(restoredToFallback.readBytes().contentEquals(byteArrayOf(1, 2, 3, 4)))

        // Case 2: Original parent path is now blocked by a regular file of the same name.
        val blockedParent = File(secondaryRoot, "BlockedParent").apply { mkdirs() }
        val blockedFile = File(blockedParent, "doc.txt").apply { writeText("saved", Charsets.UTF_8) }
        val blockedEntry = manager.moveToTrash(blockedFile, listOf(secondaryRoot), nowMillis = 6_000L)
        assertTrue(blockedParent.delete())
        blockedParent.writeText("not-a-directory", Charsets.UTF_8)

        val restoredFromBlocked = manager.restoreFromTrash(
            id = blockedEntry.id,
            allowedRoots = listOf(secondaryRoot),
            fallbackRestoreDir = fallbackDir
        )
        assertEquals(fallbackDir.canonicalFile, restoredFromBlocked.parentFile)
        assertEquals("doc.txt", restoredFromBlocked.name)
        assertEquals("saved", restoredFromBlocked.readText(Charsets.UTF_8))

        // Case 3: Original subdir missing inside a still-mounted writable root -> parent recreated cleanly.
        val recreatableParent = File(secondaryRoot, "Nested/Folder").apply { mkdirs() }
        val recreatableFile = File(recreatableParent, "note.md").apply { writeText("recreated", Charsets.UTF_8) }
        val recreatableEntry = manager.moveToTrash(recreatableFile, listOf(secondaryRoot), nowMillis = 7_000L)
        assertTrue(recreatableParent.delete())

        val restoredRecreated = manager.restoreFromTrash(
            id = recreatableEntry.id,
            allowedRoots = listOf(secondaryRoot),
            fallbackRestoreDir = fallbackDir
        )
        assertEquals(File(recreatableParent, "note.md").canonicalFile, restoredRecreated)
        assertEquals("recreated", restoredRecreated.readText(Charsets.UTF_8))
    }

    @Test
    fun trashPermanentDeleteAndEmptyTrashRemovePayloadsAndMetadata() {
        val root = tempFolder.newFolder("delete_empty").canonicalFile
        val trashDir = File(tempFolder.root, ".trash_delete")
        val manager = FilesTrashManager(trashDir)

        val f1 = File(root, "a.txt").apply { writeText("alpha", Charsets.UTF_8) }
        val f2 = File(root, "b.txt").apply { writeText("beta", Charsets.UTF_8) }
        val dir3 = File(root, "sub").apply {
            mkdirs()
            File(this, "c.txt").writeText("gamma", Charsets.UTF_8)
        }

        val e1 = manager.moveToTrash(f1, listOf(root), nowMillis = 100L)
        val e2 = manager.moveToTrash(f2, listOf(root), nowMillis = 200L)
        val e3 = manager.moveToTrash(dir3, listOf(root), nowMillis = 300L)
        assertEquals(3, manager.listTrash().size)

        assertTrue(manager.deletePermanently(e1.id))
        assertFalse("Second delete of same id should return false", manager.deletePermanently(e1.id))
        assertFalse(File(trashDir, "payload/${e1.id}").exists())
        assertEquals(listOf(e3.id, e2.id), manager.listTrash().map { it.id })

        val emptied = manager.emptyTrash()
        assertEquals(2, emptied)
        assertTrue(manager.listTrash().isEmpty())
        assertEquals(0, File(trashDir, "payload").listFiles()?.size ?: 0)
        assertEquals(0, manager.emptyTrash())
    }

    @Test
    fun trashPurgeExpiredEnforcesExactThirtyDayBoundary() {
        assertEquals(30L * 24L * 60L * 60L * 1000L, FilesTrashManager.DEFAULT_RETENTION_MILLIS)

        val root = tempFolder.newFolder("purge_boundary").canonicalFile
        val trashDir = File(tempFolder.root, ".trash_purge")
        val manager = FilesTrashManager(trashDir)

        val baseTime = 1_700_000_000_000L
        val thirtyDays = FilesTrashManager.DEFAULT_RETENTION_MILLIS

        val older = File(root, "older.txt").apply { writeText("expire me", Charsets.UTF_8) }
        val newer = File(root, "newer.txt").apply { writeText("keep me", Charsets.UTF_8) }

        val olderEntry = manager.moveToTrash(older, listOf(root), nowMillis = baseTime)
        val newerEntry = manager.moveToTrash(newer, listOf(root), nowMillis = baseTime + 1_000L)

        // 1 ms before 30-day expiry: nothing should be purged.
        assertEquals(0, manager.purgeExpired(nowMillis = baseTime + thirtyDays - 1L))
        assertEquals(2, manager.listTrash().size)

        // At exact 30-day expiry boundary (expiresAtMillis <= nowMillis): olderEntry purged, newerEntry kept.
        assertEquals(1, manager.purgeExpired(nowMillis = baseTime + thirtyDays))
        val remaining = manager.listTrash()
        assertEquals(1, remaining.size)
        assertEquals(newerEntry.id, remaining.single().id)
        assertFalse(File(trashDir, "payload/${olderEntry.id}").exists())
        assertTrue(File(trashDir, "payload/${newerEntry.id}").exists())

        // At exact expiry of newerEntry: purged cleanly.
        assertEquals(1, manager.purgeExpired(nowMillis = baseTime + 1_000L + thirtyDays))
        assertTrue(manager.listTrash().isEmpty())
    }

    @Test
    fun trashRejectsOutsideAllowedRootsTraversalProtectedRootsSymlinksAndInvalidIds() {
        val allowedRoot = tempFolder.newFolder("allowed").canonicalFile
        val outsideRoot = tempFolder.newFolder("outside").canonicalFile
        val trashDir = File(tempFolder.root, ".trash_sec")
        val fallbackDir = File(allowedRoot, "Recovered")
        val manager = FilesTrashManager(trashDir)

        val outsideFile = File(outsideRoot, "secret.txt").apply { writeText("do not touch", Charsets.UTF_8) }
        val insideSub = File(allowedRoot, "sub").apply { mkdirs() }
        val insideFile = File(insideSub, "ok.txt").apply { writeText("inside", Charsets.UTF_8) }

        // 1. Path outside allowedRoots.
        assertThrows(SecurityException::class.java) {
            manager.moveToTrash(outsideFile, listOf(allowedRoot))
        }
        assertTrue(outsideFile.exists())

        // 2. Parent traversal segment (../) escaping or referencing allowed root.
        val traversalOutside = File(allowedRoot, "../outside/secret.txt")
        assertThrows(SecurityException::class.java) {
            manager.moveToTrash(traversalOutside, listOf(allowedRoot))
        }
        val traversalInside = File(insideSub, "../sub/ok.txt")
        assertThrows(SecurityException::class.java) {
            manager.moveToTrash(traversalInside, listOf(allowedRoot))
        }
        assertTrue(insideFile.exists())

        // 3. Protected storage root itself.
        assertThrows(SecurityException::class.java) {
            manager.moveToTrash(allowedRoot, listOf(allowedRoot))
        }

        // 4. Trash directory overlap when trash sits inside allowed root.
        val nestedTrash = File(allowedRoot, ".pharos_trash")
        val nestedManager = FilesTrashManager(nestedTrash)
        val probe = File(allowedRoot, "probe.txt").apply { writeText("x", Charsets.UTF_8) }
        nestedManager.moveToTrash(probe, listOf(allowedRoot))
        assertThrows(SecurityException::class.java) {
            nestedManager.moveToTrash(nestedTrash, listOf(allowedRoot))
        }

        // 5. Invalid trash IDs rejected on restoreFromTrash and deletePermanently.
        val invalidIds = listOf(
            "",
            ".",
            "..",
            "../etc",
            "sub/id",
            "sub\\id",
            "-starts-with-dash",
            "bad id",
            "a".repeat(65)
        )
        for (badId in invalidIds) {
            assertThrows(IllegalArgumentException::class.java) {
                manager.restoreFromTrash(badId, listOf(allowedRoot), fallbackDir)
            }
            assertThrows(IllegalArgumentException::class.java) {
                manager.deletePermanently(badId)
            }
        }

        // 6. Symbolic link source rejected if OS supports symlinks.
        val symlink = File(allowedRoot, "link_to_outside.txt")
        if (tryCreateSymlink(symlink, outsideFile)) {
            assertThrows(SecurityException::class.java) {
                manager.moveToTrash(symlink, listOf(allowedRoot))
            }
            assertTrue(outsideFile.exists())
        }
    }

    // -------------------------------------------------------------------------
    // FileTransferQueue tests
    // -------------------------------------------------------------------------

    @Test
    fun transferTaskProgressFractionComputesBytesItemsAndClampsSafely() {
        val bytesPriority = FileTransferTask(
            id = "t1",
            kind = TransferKind.COPY,
            title = "Copy",
            completedItems = 1,
            totalItems = 10,
            bytesDone = 250L,
            bytesTotal = 1_000L
        )
        assertEquals(0.25f, bytesPriority.progressFraction, 0.0001f)

        val itemsFallback = FileTransferTask(
            id = "t2",
            kind = TransferKind.TRASH,
            title = "Trash",
            completedItems = 3,
            totalItems = 4,
            bytesDone = 0L,
            bytesTotal = 0L
        )
        assertEquals(0.75f, itemsFallback.progressFraction, 0.0001f)

        val zeroIndeterminate = FileTransferTask(
            id = "t3",
            kind = TransferKind.ARCHIVE,
            title = "Archive",
            completedItems = 0,
            totalItems = 0,
            bytesDone = 0L,
            bytesTotal = 0L
        )
        assertEquals(0f, zeroIndeterminate.progressFraction, 0.0001f)

        val overflowClamped = FileTransferTask(
            id = "t4",
            kind = TransferKind.MOVE,
            title = "Move",
            bytesDone = 5_000L,
            bytesTotal = 1_000L
        )
        assertEquals(1f, overflowClamped.progressFraction, 0.0001f)

        val negativeClamped = FileTransferTask(
            id = "t5",
            kind = TransferKind.EXTRACT,
            title = "Extract",
            completedItems = -5,
            totalItems = 10
        )
        assertEquals(0f, negativeClamped.progressFraction, 0.0001f)
    }

    @Test
    fun transferQueueEnqueueUpdatesProgressAndCompletesCleanly() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val queueScope = TestScope(dispatcher)
        val queue = FileTransferQueue(queueScope)
        val gate = CompletableDeferred<Unit>()

        val taskId = queue.enqueue(
            kind = TransferKind.COPY,
            title = "Copy documents",
            totalItems = 2,
            bytesTotal = 1_000L
        ) { reporter ->
            reporter.reportProgress(completedItems = 1, bytesDone = 400L)
            gate.await()
            reporter.reportProgress(completedItems = 2, bytesDone = 1_000L)
        }

        queueScope.runCurrent()
        val running = queue.tasks.value.single { it.id == taskId }
        assertEquals(TransferStatus.RUNNING, running.status)
        assertEquals(1, running.completedItems)
        assertEquals(400L, running.bytesDone)
        assertEquals(0.4f, running.progressFraction, 0.0001f)

        // Verify emitted snapshot is immutable.
        val snapshot = queue.tasks.value
        assertThrows(UnsupportedOperationException::class.java) {
            (snapshot as MutableList<FileTransferTask>).clear()
        }

        gate.complete(Unit)
        queueScope.advanceUntilIdle()

        val completed = queue.tasks.value.single { it.id == taskId }
        assertEquals(TransferStatus.COMPLETED, completed.status)
        assertEquals(2, completed.completedItems)
        assertEquals(1_000L, completed.bytesDone)
        assertEquals(1f, completed.progressFraction, 0.0001f)
        assertNull(completed.errorMessage)
    }

    @Test
    fun transferQueueCancelMarksCancelledCooperativelyAndRespectsNonCancellable() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val queueScope = TestScope(dispatcher)
        val queue = FileTransferQueue(queueScope)

        val started = CompletableDeferred<Unit>()
        val neverFinishes = CompletableDeferred<Unit>()
        var blockSawCancellation = false

        val cancellableId = queue.enqueue(
            kind = TransferKind.ARCHIVE,
            title = "Archive files",
            totalItems = 10,
            isCancellable = true
        ) { reporter ->
            reporter.reportProgress(completedItems = 1)
            started.complete(Unit)
            try {
                neverFinishes.await()
            } catch (e: kotlinx.coroutines.CancellationException) {
                blockSawCancellation = true
                throw e
            }
        }

        queueScope.runCurrent()
        assertTrue(started.isCompleted)
        queue.cancel(cancellableId)
        queueScope.advanceUntilIdle()

        val cancelled = queue.tasks.value.single { it.id == cancellableId }
        assertEquals(TransferStatus.CANCELLED, cancelled.status)
        assertNull(cancelled.errorMessage)
        assertTrue("Expected coroutine to be cancelled cooperatively", blockSawCancellation)

        // Non-cancellable task ignores cancel() and completes normally.
        val holdNonCancellable = CompletableDeferred<Unit>()
        val nonCancellableId = queue.enqueue(
            kind = TransferKind.VAULT,
            title = "Seal vault",
            totalItems = 1,
            isCancellable = false
        ) {
            holdNonCancellable.await()
        }
        queueScope.runCurrent()
        queue.cancel(nonCancellableId)
        assertEquals(TransferStatus.RUNNING, queue.tasks.value.single { it.id == nonCancellableId }.status)
        holdNonCancellable.complete(Unit)
        queueScope.advanceUntilIdle()
        assertEquals(TransferStatus.COMPLETED, queue.tasks.value.single { it.id == nonCancellableId }.status)
    }

    @Test
    fun transferQueueFailureMarksFailedWithSanitizedErrorMessage() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val queueScope = TestScope(dispatcher)
        val queue = FileTransferQueue(queueScope)

        val secretPathId = queue.enqueue(
            kind = TransferKind.MOVE,
            title = "Move secret",
            totalItems = 1
        ) {
            throw IllegalStateException("Failed at /data/private/file with token=abc123")
        }

        val notFoundId = queue.enqueue(
            kind = TransferKind.RESTORE,
            title = "Restore missing",
            totalItems = 1
        ) {
            throw FileNotFoundException("/storage/emulated/0/missing.txt")
        }

        val permissionId = queue.enqueue(
            kind = TransferKind.DELETE,
            title = "Delete protected",
            totalItems = 1
        ) {
            throw SecurityException("Access denied to /root/secret")
        }

        val safeMsgId = queue.enqueue(
            kind = TransferKind.EXTRACT,
            title = "Extract archive",
            totalItems = 1
        ) {
            throw IllegalStateException("Archive header is damaged")
        }

        queueScope.advanceUntilIdle()

        val secretTask = queue.tasks.value.single { it.id == secretPathId }
        assertEquals(TransferStatus.FAILED, secretTask.status)
        assertNotNull(secretTask.errorMessage)
        assertFalse(secretTask.errorMessage!!.contains("/data/private"))
        assertFalse(secretTask.errorMessage!!.contains("token"))
        assertEquals("Operation failed", secretTask.errorMessage)

        val notFoundTask = queue.tasks.value.single { it.id == notFoundId }
        assertEquals(TransferStatus.FAILED, notFoundTask.status)
        assertEquals("File not found", notFoundTask.errorMessage)

        val permTask = queue.tasks.value.single { it.id == permissionId }
        assertEquals(TransferStatus.FAILED, permTask.status)
        assertEquals("Permission denied", permTask.errorMessage)

        val safeTask = queue.tasks.value.single { it.id == safeMsgId }
        assertEquals(TransferStatus.FAILED, safeTask.status)
        assertEquals("Archive header is damaged", safeTask.errorMessage)
    }

    @Test
    fun transferQueueDismissAndClearFinishedKeepRunningTasks() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val queueScope = TestScope(dispatcher)
        val queue = FileTransferQueue(queueScope)

        val runningGate = CompletableDeferred<Unit>()
        val runningId = queue.enqueue(TransferKind.COPY, "Active copy", totalItems = 2) {
            runningGate.await()
        }
        val completedId = queue.enqueue(TransferKind.TRASH, "Done trash", totalItems = 1) {
            it.reportProgress(1)
        }
        val failedId = queue.enqueue(TransferKind.EXTRACT, "Broken zip", totalItems = 1) {
            throw IOException("Corrupt stream")
        }
        val cancelGate = CompletableDeferred<Unit>()
        val cancelledId = queue.enqueue(TransferKind.MOVE, "Cancel move", totalItems = 1) {
            cancelGate.await()
        }

        queueScope.runCurrent()
        queue.cancel(cancelledId)
        queueScope.advanceUntilIdle()

        // Running task cannot be dismissed while still RUNNING.
        queue.dismiss(runningId)
        assertTrue(queue.tasks.value.any { it.id == runningId })

        // Dismiss single completed task.
        queue.dismiss(completedId)
        assertFalse(queue.tasks.value.any { it.id == completedId })
        assertEquals(3, queue.tasks.value.size)

        // clearFinished removes FAILED and CANCELLED but keeps RUNNING.
        queue.clearFinished()
        assertEquals(listOf(runningId), queue.tasks.value.map { it.id })
        assertFalse(queue.tasks.value.any { it.id == failedId })
        assertFalse(queue.tasks.value.any { it.id == cancelledId })

        runningGate.complete(Unit)
        queueScope.advanceUntilIdle()
        assertEquals(TransferStatus.COMPLETED, queue.tasks.value.single { it.id == runningId }.status)
        queue.clearFinished()
        assertTrue(queue.tasks.value.isEmpty())
    }

    @Test
    fun transferQueueHandlesRealDispatcherCancellationSafely() = runBlocking {
        val realScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val queue = FileTransferQueue(realScope)
            val started = CompletableDeferred<Unit>()
            val hold = CompletableDeferred<Unit>()
            val workerCancelled = CompletableDeferred<Unit>()
            val id = queue.enqueue(TransferKind.COPY, "Background copy", totalItems = 1) {
                started.complete(Unit)
                try {
                    hold.await()
                } catch (e: CancellationException) {
                    workerCancelled.complete(Unit)
                    throw e
                }
            }
            withTimeout(15_000L) { started.await() }
            queue.cancel(id)
            withTimeout(15_000L) { workerCancelled.await() }
            val finalState = withTimeout(15_000L) {
                queue.tasks.first { list -> list.firstOrNull { it.id == id }?.status == TransferStatus.CANCELLED }
            }
            assertEquals(TransferStatus.CANCELLED, finalState.single { it.id == id }.status)
        } finally {
            realScope.cancel()
        }
    }

    // -------------------------------------------------------------------------
    // Quick Preview helper tests
    // -------------------------------------------------------------------------

    @Test
    fun classifyQuickPreviewKindMatchesTextImageAndUnsupportedExtensionsAndMimes() {
        assertEquals(256L * 1024L, MAX_QUICK_PREVIEW_TEXT_BYTES)
        assertEquals(2048, MAX_QUICK_PREVIEW_IMAGE_DIM_PX)

        val textExtensions = listOf(
            "txt", "md", "log", "json", "xml", "yaml", "yml", "csv",
            "kt", "java", "py", "js", "ts", "html", "css", "sh",
            "ini", "conf", "properties", "toml", "gradle", "sql"
        )
        for (ext in textExtensions) {
            assertEquals(
                "Expected TEXT for .$ext",
                QuickPreviewKind.TEXT,
                classifyQuickPreviewKind("sample.$ext")
            )
            assertEquals(
                "Expected TEXT for uppercase .$ext",
                QuickPreviewKind.TEXT,
                classifyQuickPreviewKind("SAMPLE.${ext.uppercase()}")
            )
        }

        val imageExtensions = listOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
        for (ext in imageExtensions) {
            assertEquals(
                "Expected IMAGE for .$ext",
                QuickPreviewKind.IMAGE,
                classifyQuickPreviewKind("photo.$ext")
            )
            assertEquals(
                "Expected IMAGE for uppercase .$ext",
                QuickPreviewKind.IMAGE,
                classifyQuickPreviewKind("PHOTO.${ext.uppercase()}")
            )
        }

        val unsupportedFiles = listOf(
            "manual.pdf",
            "release.apk",
            "archive.zip",
            "secret.phvault",
            "sheet.xlsx",
            "doc.docx",
            "movie.mp4",
            "vector.svg",
            "contact.vcf",
            "event.ics",
            "binary.bin",
            "noextension"
        )
        for (name in unsupportedFiles) {
            assertEquals(
                "Expected UNSUPPORTED for $name",
                QuickPreviewKind.UNSUPPORTED,
                classifyQuickPreviewKind(name)
            )
        }

        // Blocked extensions must stay UNSUPPORTED even if MIME claims text/plain or image/png.
        assertEquals(QuickPreviewKind.UNSUPPORTED, classifyQuickPreviewKind("report.pdf", "text/plain"))
        assertEquals(QuickPreviewKind.UNSUPPORTED, classifyQuickPreviewKind("icon.svg", "image/png"))

        // Extensionless files fall back to MIME safely.
        assertEquals(QuickPreviewKind.TEXT, classifyQuickPreviewKind("README", "text/plain; charset=utf-8"))
        assertEquals(QuickPreviewKind.TEXT, classifyQuickPreviewKind("config", "application/json"))
        assertEquals(QuickPreviewKind.IMAGE, classifyQuickPreviewKind("avatar", "image/webp"))
        assertEquals(QuickPreviewKind.UNSUPPORTED, classifyQuickPreviewKind("card", "text/vcard"))
        assertEquals(QuickPreviewKind.UNSUPPORTED, classifyQuickPreviewKind("blob", "application/octet-stream"))
    }

    @Test
    fun readBoundedPreviewTextEnforcesExact256KbTruncationBoundary() {
        val exactLimit = MAX_QUICK_PREVIEW_TEXT_BYTES.toInt()
        val exactContent = "a".repeat(exactLimit)
        val exactFile = tempFolder.newFile("exact_256kb.txt").apply {
            writeBytes(exactContent.toByteArray(StandardCharsets.UTF_8))
        }

        val (exactText, exactTruncated) = readBoundedPreviewText(exactFile)
        assertFalse("File at exact 256 KB must not be flagged truncated", exactTruncated)
        assertEquals(exactLimit, exactText.length)
        assertEquals(exactContent, exactText)

        val overByOneFile = tempFolder.newFile("over_256kb.txt").apply {
            writeBytes((exactContent + "Z").toByteArray(StandardCharsets.UTF_8))
        }

        val (overText, overTruncated) = readBoundedPreviewText(overByOneFile)
        assertTrue("File at 256 KB + 1 byte must be flagged truncated", overTruncated)
        assertEquals(exactLimit, overText.length)
        assertEquals(exactContent, overText)
        assertFalse(overText.endsWith("Z"))

        val smallFile = tempFolder.newFile("small.txt").apply { writeText("Hello, Pharos!", Charsets.UTF_8) }
        val (smallText, smallTruncated) = readBoundedPreviewText(smallFile)
        assertFalse(smallTruncated)
        assertEquals("Hello, Pharos!", smallText)
    }

    @Test
    fun readBoundedPreviewTextPreservesUtf8SafetyAcrossMultiByteBoundaries() {
        // 2-byte UTF-8 Cyrillic ('Ж' = D0 96) split across the exact 256 KB boundary:
        // 1 ASCII byte + 131072 Cyrillic chars = 262145 bytes -> byte 262144 is the lead byte of the last 'Ж'.
        val cyrillicCount = (MAX_QUICK_PREVIEW_TEXT_BYTES / 2L).toInt()
        val payload256kCyrillic = "A" + "Ж".repeat(cyrillicCount)
        val cyrillicFile = tempFolder.newFile("cyrillic_boundary.txt").apply {
            writeBytes(payload256kCyrillic.toByteArray(StandardCharsets.UTF_8))
        }
        val (cyrText, cyrTruncated) = readBoundedPreviewText(cyrillicFile)
        assertTrue(cyrTruncated)
        assertFalse("Must not emit U+FFFD replacement char at truncated 2-byte boundary", cyrText.contains('\uFFFD'))
        assertEquals("A" + "Ж".repeat(cyrillicCount - 1), cyrText)

        // 3-byte UTF-8 ('\u20AC' Euro sign = E2 82 AC) split after 1 and 2 bytes.
        val euroFile = tempFolder.newFile("euro.txt").apply {
            writeBytes("ab\u20AC\u20AC".toByteArray(StandardCharsets.UTF_8))
        }
        val (euroCut1, euroTrunc1) = readBoundedPreviewText(euroFile, maxBytes = 3L)
        assertTrue(euroTrunc1)
        assertEquals("ab", euroCut1)
        assertFalse(euroCut1.contains('\uFFFD'))

        val (euroCut2, euroTrunc2) = readBoundedPreviewText(euroFile, maxBytes = 4L)
        assertTrue(euroTrunc2)
        assertEquals("ab", euroCut2)
        assertFalse(euroCut2.contains('\uFFFD'))

        val (euroExact, euroTruncExact) = readBoundedPreviewText(euroFile, maxBytes = 5L)
        assertTrue(euroTruncExact)
        assertEquals("ab\u20AC", euroExact)

        // 4-byte UTF-8 (U+1D54A mathematical symbol = F0 9D 95 8A) split across custom maxBytes = 5.
        val mathSym = "\uD835\uDD4A"
        val fourByteFile = tempFolder.newFile("four_byte.txt").apply {
            writeBytes(("xy" + mathSym + "z").toByteArray(StandardCharsets.UTF_8))
        }
        val (fourText, fourTruncated) = readBoundedPreviewText(fourByteFile, maxBytes = 5L)
        assertTrue(fourTruncated)
        assertEquals("xy", fourText)
        assertFalse(fourText.contains('\uFFFD'))

        // Invalid raw UTF-8 byte sequence in non-truncated file decodes safely without throwing.
        val malformedFile = tempFolder.newFile("malformed.txt").apply {
            writeBytes(byteArrayOf(0x41, 0xFF.toByte(), 0x42))
        }
        val (malformedText, malformedTruncated) = readBoundedPreviewText(malformedFile)
        assertFalse(malformedTruncated)
        assertEquals("A\uFFFDB", malformedText)

        // Edge cases: maxBytes = 0, negative maxBytes, missing file, symlink.
        val emptyFile = tempFolder.newFile("empty.txt")
        assertEquals("" to false, readBoundedPreviewText(emptyFile, maxBytes = 0L))
        assertEquals("" to true, readBoundedPreviewText(malformedFile, maxBytes = 0L))
        assertThrows(IllegalArgumentException::class.java) {
            readBoundedPreviewText(emptyFile, maxBytes = -1L)
        }
        assertThrows(IOException::class.java) {
            readBoundedPreviewText(File(tempFolder.root, "does_not_exist.txt"))
        }

        val link = File(tempFolder.root, "preview_symlink.txt")
        if (tryCreateSymlink(link, emptyFile)) {
            assertThrows(IOException::class.java) {
                readBoundedPreviewText(link)
            }
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private fun <T : Throwable> assertThrows(expected: Class<T>, block: () -> Unit): T {
        try {
            block()
        } catch (t: Throwable) {
            if (expected.isInstance(t)) {
                return requireNotNull(expected.cast(t))
            }
            fail("Expected ${expected.simpleName} but caught ${t::class.java.simpleName}: ${t.message}")
        }
        fail("Expected ${expected.simpleName} to be thrown")
        throw AssertionError("Unreachable")
    }

    private fun tryCreateSymlink(link: File, target: File): Boolean {
        return try {
            Files.createSymbolicLink(link.toPath(), target.toPath())
            true
        } catch (_: UnsupportedOperationException) {
            false
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}
